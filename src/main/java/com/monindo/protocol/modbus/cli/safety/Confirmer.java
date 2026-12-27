package com.monindo.protocol.modbus.cli.safety;

import com.monindo.protocol.modbus.cli.Ascii;
import java.io.Console;
import java.util.List;
import java.util.Optional;

/**
 * Asks a person to confirm a change, on the terminal and not on standard input: a pipe or a script cannot answer. With
 * no terminal, the answer is empty and the change needs {@code --yes}. It also asks for a password, with no echo.
 */
@FunctionalInterface
public interface Confirmer {

    /**
     * Asks one question.
     *
     * @param question the question, on one line
     * @return {@code true} for yes, {@code false} for any other answer, or empty when no terminal can ask
     */
    Optional<Boolean> ask(String question);

    /**
     * Asks to confirm a plan. A page shows each change; a terminal asks the question.
     *
     * @param plan every change that the command can send, in order
     * @param question the question, on one line
     * @return as {@link #ask(String)}
     */
    default Optional<Boolean> ask(List<Change> plan, String question) {
        return ask(question);
    }

    /**
     * Asks for a password, with no echo. The caller clears the array after use.
     *
     * @param prompt the prompt, on one line
     * @return the password, or empty when no terminal can ask
     */
    default Optional<char[]> password(String prompt) {
        return Optional.empty();
    }

    /** The terminal of the process ({@link System#console()}). */
    static Confirmer terminal() {
        return new Confirmer() {
            @Override
            public Optional<Boolean> ask(String question) {
                Console console = System.console();
                if (console == null) {
                    return Optional.empty();
                }
                String answer = console.readLine("%s", question + " [yes/no] ");
                return Optional.of(yes(answer));
            }

            @Override
            public Optional<char[]> password(String prompt) {
                Console console = System.console();
                if (console == null) {
                    return Optional.empty();
                }
                return Optional.ofNullable(console.readPassword("%s", prompt + ": "));
            }
        };
    }

    /** Whether an answer is yes: {@code yes} or {@code y}, in any case. */
    static boolean yes(String answer) {
        if (answer == null) {
            return false;
        }
        String a = Ascii.lower(answer.strip());
        return a.equals("yes") || a.equals("y");
    }
}
