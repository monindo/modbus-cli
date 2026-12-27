package com.monindo.protocol.modbus.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The texts of a report: on one line, cut, and never with a half of a character. */
class ProbeReportTextTest {

    @Test
    void aLongTextIsNotCutInsideACharacter() {
        String line = "a".repeat(ProbeReport.MAX_TEXT - 1);
        assertThat(ProbeReport.text(line + "\uD83D\uDE00" + "b")).isEqualTo(line);
        assertThat(ProbeReport.text(line + "bc\n")).isEqualTo(line + "b");
        assertThat(ProbeReport.text("a\nb")).isEqualTo("a\\nb");
    }
}
