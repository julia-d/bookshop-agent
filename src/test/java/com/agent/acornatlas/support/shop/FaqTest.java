package com.agent.acornatlas.support.shop;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.agent.acornatlas.support.shop.dto.FaqEntry;

class FaqTest {

    private final Faq faq = new Faq();

    @Test
    void readsEverySectionOfFaqMd() {
        assertThat(faq.entries()).extracting(FaqEntry::title)
            .contains("Shipping times and delivery", "Returns", "Damaged or wrong items", "Pre-orders",
                    "School and bulk orders", "Gift wrapping");
    }

    @Test
    void shippingQuestionFindsShippingFirst() {
        assertThat(faq.search("How long does shipping take?")).hasSizeBetween(1, 2)
            .first()
            .extracting(FaqEntry::title)
            .isEqualTo("Shipping times and delivery");
    }

    @Test
    void giftWrapQuestionFindsGiftWrapping() {
        assertThat(faq.search("Can you gift wrap it?")).first()
            .extracting(FaqEntry::title)
            .isEqualTo("Gift wrapping");
    }

    @Test
    void returnsTheTopTwoAtMost() {
        assertThat(faq.search("return a damaged book refund within 30 days of delivery")).hasSize(2)
            .extracting(FaqEntry::title)
            .containsExactlyInAnyOrder("Returns", "Damaged or wrong items");
    }

    @Test
    void unrelatedQuestionFindsNothing() {
        assertThat(faq.search("xylophone quartz")).isEmpty();
        assertThat(faq.search("   ")).isEmpty();
    }

}
