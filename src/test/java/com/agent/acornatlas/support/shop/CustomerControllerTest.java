package com.agent.acornatlas.support.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

@OfflineSpringBootTest
@AutoConfigureMockMvc
class CustomerControllerTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void listsTheThreeSeededCustomersWithMayaFirst() {
        assertThat(mvc.get().uri("/api/customers"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.length()", length -> assertThat(length).isEqualTo(3))
            .hasPathSatisfying("$[0].name", name -> assertThat(name).isEqualTo("Maya Chen"))
            .hasPathSatisfying("$[*].id",
                    ids -> assertThat(ids).asInstanceOf(LIST)
                        .containsExactlyInAnyOrder("maya", "daniel", "priya"));
    }

}
