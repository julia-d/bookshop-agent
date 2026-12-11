package com.bookshop.support.session;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import org.junit.jupiter.api.Test;

class SessionMemoryPropertiesTest {

    @Test
    void keepLastTurnsMustBeBelowCompactionTurns() {
        assertThatNoException().isThrownBy(() -> new SessionMemoryProperties(8, 4));
        assertThatIllegalArgumentException().isThrownBy(() -> new SessionMemoryProperties(4, 4));
        assertThatIllegalArgumentException().isThrownBy(() -> new SessionMemoryProperties(8, 0));
    }

}
