package com.bookshop.support.shop;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.bookshop.support.shop.dto.FaqEntryDto;

/**
 * The shop FAQ from {@code faq.md}, one entry per {@code ## } section, with a plain keyword
 * search (no vector store).
 */
@Component
public class Faq {

    private static final int TOP = 2;

    /** Words too common to say anything about the question. */
    private static final Set<String> STOP_WORDS = Set.of("a", "an", "and", "are", "can", "do", "does", "for",
            "how", "i", "if", "in", "is", "it", "me", "my", "of", "on", "or", "the", "to", "we", "what", "when",
            "where", "with", "you", "your", "our", "us", "be", "have", "has", "was", "will", "would", "about");

    private final List<FaqEntryDto> entries;

    public Faq() {
        this(read(new ClassPathResource("faq.md")));
    }

    Faq(String markdown) {
        this.entries = parse(markdown);
    }

    public List<FaqEntryDto> entries() {
        return entries;
    }

    /**
     * The best two entries for the question, best first: title words count double. Entries
     * sharing no word with the question are left out.
     */
    public List<FaqEntryDto> search(String question) {
        Set<String> words = words(question == null ? "" : question);
        if (words.isEmpty()) {
            return List.of();
        }
        record Scored(FaqEntryDto entry, int score) {
        }
        return entries.stream()
            .map(entry -> new Scored(entry, score(entry, words)))
            .filter(scored -> scored.score() > 0)
            .sorted(Comparator.comparingInt(Scored::score).reversed())
            .limit(TOP)
            .map(Scored::entry)
            .toList();
    }

    private static int score(FaqEntryDto entry, Set<String> questionWords) {
        Set<String> title = words(entry.title());
        Set<String> text = words(entry.text());
        int score = 0;
        for (String word : questionWords) {
            if (matches(title, word)) {
                score += 2;
            }
            if (matches(text, word)) {
                score += 1;
            }
        }
        return score;
    }

    /** Exact word, or a shared stem of at least 4 letters ("wrap" ~ "wrapping", "ship" ~ "shipping"). */
    private static boolean matches(Set<String> words, String word) {
        if (words.contains(word)) {
            return true;
        }
        if (word.length() < 4) {
            return false;
        }
        return words.stream().anyMatch(w -> w.length() >= 4 && (w.startsWith(word) || word.startsWith(w)));
    }

    static Set<String> words(String text) {
        return Arrays.stream(text.toLowerCase().split("[^\\p{L}\\p{N}]+"))
            .filter(word -> word.length() > 1 && !STOP_WORDS.contains(word))
            .collect(Collectors.toSet());
    }

    private static List<FaqEntryDto> parse(String markdown) {
        List<FaqEntryDto> entries = new ArrayList<>();
        String title = null;
        StringBuilder text = new StringBuilder();
        for (String line : markdown.split("\\R")) {
            if (line.startsWith("## ")) {
                if (title != null) {
                    entries.add(new FaqEntryDto(title, text.toString().strip()));
                }
                title = line.substring(3).strip();
                text.setLength(0);
            }
            else if (title != null) {
                text.append(line).append('\n');
            }
        }
        if (title != null) {
            entries.add(new FaqEntryDto(title, text.toString().strip()));
        }
        return List.copyOf(entries);
    }

    private static String read(ClassPathResource resource) {
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("Cannot read " + resource, ex);
        }
    }

}
