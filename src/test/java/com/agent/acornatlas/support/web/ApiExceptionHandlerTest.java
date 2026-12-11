package com.agent.acornatlas.support.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;

class ApiExceptionHandlerTest {

    @Test
    void anUnexpectedErrorIsA500WithoutItsMessage() {
        ProblemDetail problem = new ApiExceptionHandler()
            .unexpected(new IllegalStateException("SELECT * FROM customer failed at jdbc:h2:file:./data/acorn"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getProperties()).containsEntry("code", "internal-error");
        assertThat(problem.getDetail()).isEqualTo("Something went wrong.");
    }

}
