package com.monindo.protocol.modbus.cli.skills;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.cli.CliRun;
import com.monindo.protocol.modbus.cli.Host;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The files of the skills, their front matter, their links and the command lines that they show. */
class SkillsContentTest {

    private static final Path ROOT = Path.of(System.getProperty("modbus.basedir", "."),
            "src/main/resources/com/monindo/protocol/modbus/cli/skills");

    @Test
    void theIndexListsEveryFile() throws IOException {
        List<String> index = Files.readAllLines(ROOT.resolve("index.txt")).stream()
                .filter(l -> !l.isBlank() && !l.startsWith("#")).toList();
        try (var files = Files.walk(ROOT)) {
            assertThat(files.filter(Files::isRegularFile).map(p -> ROOT.relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.equals("index.txt") && !p.equals("LICENSE")))
                    .containsExactlyInAnyOrderElementsOf(index);
        }
    }

    @Test
    void eachSkillHasItsFrontMatterAndItsLinks() {
        for (Skill skill : Bundle.skills()) {
            assertThat(skill.name()).matches("modbus(-[a-z]+)+");
            assertThat(skill.description()).hasSizeBetween(1, 1024);
            for (SkillFile file : skill.files()) {
                Matcher link = Pattern.compile("\\]\\(([a-z/.-]+\\.md)\\)").matcher(file.text());
                while (link.find()) {
                    assertThat(skill.files()).extracting(SkillFile::path)
                            .contains(skill.name() + "/" + link.group(1));
                }
            }
        }
    }

    /** A new command must be taught by a skill: its name shows as a command line or as `code`. */
    @Test
    void eachCommandIsInASkill() {
        String text = Bundle.skills().stream().flatMap(s -> s.files().stream()).map(SkillFile::text)
                .collect(Collectors.joining("\n"));
        Matcher path = Pattern.compile("\"path\": \"modbus ([a-z -]+)\"")
                .matcher(CliRun.of(Host.system(), "describe").out());
        List<String> missing = new ArrayList<>();
        while (path.find()) {
            String command = path.group(1);
            // A shell completion script is for a person; an agent has no use for it.
            if (!command.equals("completion")
                    && !Pattern.compile("(?m)(`(modbus )?|^modbus .*\\s)" + command + "(?![a-z-])").matcher(text).find()) {
                missing.add(command);
            }
        }
        assertThat(missing).isEmpty();
    }

    /** Every `modbus ...` line of a code block parses: a wrong option would end with exit code 2 and a usage text. */
    @Test
    void theCommandLinesExist() {
        List<String> lines = new ArrayList<>();
        for (Skill skill : Bundle.skills()) {
            for (SkillFile file : skill.files()) {
                boolean code = false;
                for (String line : file.text().split("\n")) {
                    if (line.startsWith("```")) {
                        code = !code;
                    } else if (code && line.startsWith("modbus ")) {
                        lines.add(line);
                    }
                }
            }
        }
        assertThat(lines).isNotEmpty();
        CliRun describe = CliRun.of(Host.system(), "describe");
        for (String line : lines) {
            for (String word : line.split(" ")) {
                if (word.startsWith("--")) {
                    assertThat(describe.out()).as(line).contains("\"" + word + "\"");
                }
            }
            String command = Arrays.stream(line.split(" ")).skip(1)
                    .filter(w -> describe.out().contains("\"path\": \"modbus " + w + "\"")).findFirst().orElse(null);
            assertThat(command).as(line).isNotNull();
        }
    }
}
