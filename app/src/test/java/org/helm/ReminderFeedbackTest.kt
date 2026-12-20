package org.helm

import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderFeedbackTest {
    @Test fun everyAttemptUsesTheExistingAudibleChannelByDefault() {
        for (sent in 0..98) assertEquals("first", feedbackChannel(sent))
    }

    @Test fun disablingRepeatSoundLeavesTheFirstAlertAlone() {
        assertEquals("first", feedbackChannel(0, false))
        assertEquals("repeat", feedbackChannel(1, false))
        assertEquals("repeat", feedbackChannel(2, false))
    }

    @Test fun changeAppliesToTheNextAttemptOfAnExistingOccurrence() {
        assertEquals("first", feedbackChannel(0, true))
        assertEquals("repeat", feedbackChannel(1, false))
        assertEquals("first", feedbackChannel(2, true))
    }
}
