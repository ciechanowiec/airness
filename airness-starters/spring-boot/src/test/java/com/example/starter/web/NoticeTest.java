package com.example.starter.web;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class NoticeTest {

    @Test
    void readsANoticeBackFromItsName() {
        assertEquals(Optional.of(Notice.SAVED), Notice.named("SAVED"));
    }

    @Test
    void readsNoNoticeFromANameNoneCarries() {
        assertTrue(Notice.named("ANYTHING").isEmpty());
    }

    @Test
    void redirectsToThePathCarryingItsName() {
        assertEquals("redirect:/tasks?notice=DELETED", Notice.DELETED.redirect("/tasks"));
    }

    @Test
    void namesTheKeyItsWordingIsWrittenUnder() {
        assertEquals("notice.portraitChanged", Notice.PORTRAIT_CHANGED.key());
    }

    @Test
    void tellsAFailureApartFromAConfirmation() {
        assertAll(
            () -> assertTrue(Notice.TEST_EMAIL_FAILED.failure()),
            () -> assertFalse(Notice.TEST_EMAIL_SENT.failure())
        );
    }
}
