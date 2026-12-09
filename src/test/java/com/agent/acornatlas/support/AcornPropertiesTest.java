package com.agent.acornatlas.support;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import org.junit.jupiter.api.Test;

class AcornPropertiesTest {

    @Test
    void keepLastTurnsMustBeBelowCompactionTurns() {
        assertThatNoException().isThrownBy(() -> new AcornProperties.Session(8, 4));
        assertThatIllegalArgumentException().isThrownBy(() -> new AcornProperties.Session(4, 4));
        assertThatIllegalArgumentException().isThrownBy(() -> new AcornProperties.Session(8, 0));
    }

}
