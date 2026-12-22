package com.monindo.protocol.modbus.cli.output;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Text for a terminal, tables and CSV. */
class OutputTest {

    @Test
    void textCannotControlTheTerminal() {
        assertThat(Text.escape("a\u001b[2Jb")).isEqualTo("a\\u001b[2Jb");
        assertThat(Text.escape("l1\nl2\r\tx")).isEqualTo("l1\\nl2\\r\\tx");
        assertThat(Text.escape("\u0085\u2028\u2029\u007f")).isEqualTo("\\u0085\\u2028\\u2029\\u007f");
        assertThat(Text.escape("\ud800x")).isEqualTo("\\ud800x");
        assertThat(Text.escape("x\udc00")).isEqualTo("x\\udc00");
        assertThat(Text.escape("😀 é")).isEqualTo("😀 é");
        assertThat(Text.escape(null)).isEmpty();
        assertThat(Text.oneLine("x".repeat(400))).hasSizeLessThan(310).endsWith("…");
    }

    @Test
    void tablesAlignAndEscape() {
        String t = new Table("A", "LONG HEADER").row("x\ny", null).row(1, "é😀").render();
        assertThat(t.lines()).containsExactly("A     LONG HEADER", "x\\ny", "1     é😀");
        assertThat(new Table("A").size()).isZero();
    }

    @Test
    void csvQuotesWhatItMust() {
        assertThat(Csv.line(Arrays.asList("a", "b,c", "d\"e", null, " f", "g\nh"))).isEqualTo(
                "a,\"b,c\",\"d\"\"e\",,\" f\",\"g\nh\"\r\n");
        assertThat(Csv.parse("a, \"b,c\" ,\"d\"\"e\",")).containsExactly("a", "b,c", "d\"e", "");
        assertThat(Csv.parse("")).containsExactly("");
        assertThatThrownBy(() -> Csv.parse("\"a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Csv.parse("\"a\"b")).isInstanceOf(IllegalArgumentException.class);
    }
}
