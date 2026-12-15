package com.bookshop.support.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.file.Path;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.FileCheckpointStore;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.session.SessionFeature;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;

/**
 * Phase 3 spike (SPEC 8): pause a run for staff, "restart" (build the agent again over the same
 * session store and file checkpoints), resume, and check that session memory comes out right.
 * Plain objects, no Spring, the same shape as the real graph.
 */
class ApprovalSpikeTest {

    @TempDir
    Path checkpoints;

    /** Stands in for the JDBC session store: it outlives the "restart". */
    private final SessionService sessions = DefaultSessionService.builder()
        .sessionRepository(InMemorySessionRepository.builder().build())
        .build();

    @ParameterizedTest(name = "session feature enabled first: {0}")
    @ValueSource(booleans = { true, false })
    void pauseRestartResumeKeepsTheWholeTurnInSessionMemory(boolean sessionFirst) {
        CheckpointStore store = new FileCheckpointStore(checkpoints.toFile());
        String session = "spike-" + sessionFirst;

        // Before the restart: a normal turn, then a turn that pauses for staff
        ScriptedChatModel before = new ScriptedChatModel()
            .reply("{\"reply\":\"Hello Maya!\",\"action\":null}")
            .reply("{\"reply\":\"I'll ask Sam about a refund.\",\"action\":\"REFUND\"}");
        Agent<String, String> agent = agent(before, store, sessionFirst);
        assertThat(agent.result("Hi", RunIdentification.forSession(session)).output()).isEqualTo("Hello Maya!");
        InteractionRequiredException pause = assertThatExceptionOfType(InteractionRequiredException.class)
            .isThrownBy(() -> agent.result("My book arrived torn.", RunIdentification.forSession(session)))
            .actual();
        assertThat(pause.getPayload()).isEqualTo("approve REFUND?");
        // Nothing of the paused run is stored yet: SessionFeature appends on completion only
        assertThat(describe(sessions.getActiveMessages(session)))
            .containsExactly("USER:Hi", "ASSISTANT:{\"reply\":\"Hello Maya!\",\"action\":null}");

        // After the restart: a new model (the support assistant's reply must not be asked for
        // again) and a new agent
        ScriptedChatModel after = new ScriptedChatModel().reply("Good news: Sam approved your refund.");
        String output = agent(after, store, sessionFirst)
            .resumeResult(pause.getRunId(), new Decision(true, "Sorry about that"))
            .output();

        assertThat(output).isEqualTo("Good news: Sam approved your refund.");
        // The support assistant was not asked again: the only call after the restart is the
        // follow-up
        assertThat(after.getPrompts()).hasSize(1);
        // The follow-up sees the whole chat, restored from the checkpoint, plus the private note
        assertThat(describe(after.lastPrompt().getInstructions())).containsExactly("USER:Hi",
                "ASSISTANT:{\"reply\":\"Hello Maya!\",\"action\":null}", "USER:My book arrived torn.",
                "ASSISTANT:{\"reply\":\"I'll ask Sam about a refund.\",\"action\":\"REFUND\"}",
                "USER:[Shop system note] Sam approved the refund. Note: Sorry about that. Write the follow-up.");
        // The session holds the whole turn once, without the note: the support assistant's replies
        // as raw JSON
        assertThat(describe(sessions.getActiveMessages(session))).containsExactly("USER:Hi",
                "ASSISTANT:{\"reply\":\"Hello Maya!\",\"action\":null}", "USER:My book arrived torn.",
                "ASSISTANT:{\"reply\":\"I'll ask Sam about a refund.\",\"action\":\"REFUND\"}",
                "ASSISTANT:Good news: Sam approved your refund.");
        // The run completed, so its checkpoints are gone
        assertThat(store.getLatestSnapshot(pause.getRunId())).isNull();
    }

    /**
     * The real graph's shape: support assistant → (proposal?) pause → follow-up (FORKED) → remember.
     */
    private Agent<String, String> agent(ScriptedChatModel model, CheckpointStore store, boolean sessionFirst) {
        ChatClientAgent<String, Reply> supportAssistant = ChatClientAgent.builder(ChatClient.create(model))
            .outputType(Reply.class)
            .build();
        ChatClientAgent<String, String> followUpAgent = ChatClientAgent.builder(ChatClient.create(model)).build();

        Node<String, Reply> supportAssistantNode = AgentNodes.subAgent("supportAssistant", supportAssistant);
        Node<Reply, Decision> awaitStaff = AgentNodes.interrupt("awaitStaff", Reply.class, Decision.class,
                reply -> "approve " + reply.action() + "?");
        Node<String, String> followUp = AgentNodes.subAgent("followUp", followUpAgent,
                ExecutionContextPropagation.FORKED);
        Node<String, String> remember = AgentNodes.contributeMessage("remember", String.class, AssistantMessage::new);

        Graph<String, String> graph = Graph.builder()
            .inputType(String.class)
            .outputType(String.class)
            .build(g -> g.edge(g.start, supportAssistantNode)
                .edge(supportAssistantNode, g.end, reply -> reply.action() == null, Reply::reply)
                .conditionalEdge(supportAssistantNode, awaitStaff, reply -> reply.action() != null)
                .edge(awaitStaff, followUp, null,
                        decision -> "[Shop system note] Sam " + (decision.approved() ? "approved" : "declined")
                                + " the refund. Note: " + decision.note() + ". Write the follow-up.")
                .edge(followUp, remember)
                .edge(remember, g.end));

        SessionFeature session = new SessionFeature(sessions);
        CheckpointFeature checkpoint = new CheckpointFeature(store);
        var builder = GraphAgent.builder(graph).name("spike");
        builder = sessionFirst ? builder.enable(session).enable(checkpoint) : builder.enable(checkpoint).enable(session);
        return builder.build();
    }

    private static List<String> describe(List<Message> messages) {
        return messages.stream().map(message -> message.getMessageType() + ":" + message.getText()).toList();
    }

    record Reply(String reply, @Nullable String action) {
    }

    record Decision(boolean approved, String note) {
    }

}
