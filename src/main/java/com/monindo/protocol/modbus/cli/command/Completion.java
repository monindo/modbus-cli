package com.monindo.protocol.modbus.cli.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The completion scripts of {@code modbus completion}, made from the {@link Description} model, so that they follow
 * the commands. Device and object names come from {@code modbus __complete}, which reads only the cache and prints
 * only tokens of {@link #TOKEN}: a shell never expands text of a device.
 */
final class Completion {

    /** What {@code __complete} may print: no character that a shell expands or quotes. */
    static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9@._,:-]{1,128}");

    private final List<Node> nodes = new ArrayList<>();
    private final List<Description.Opt> globals;

    /** One command of the tree, with its path ({@code ""}, {@code "ede"}, {@code "ede export"}). */
    private record Node(String path, Description.Command command) {
    }

    private Completion(Description.Cli cli) {
        globals = cli.root().options().stream().filter(Description.Opt::global).toList();
        add("", cli.root());
    }

    private void add(String path, Description.Command c) {
        nodes.add(new Node(path, c));
        for (Description.Command sub : c.commands()) {
            add(path.isEmpty() ? sub.name() : path + " " + sub.name(), sub);
        }
    }

    /** The script for a shell: {@code bash}, {@code zsh}, {@code fish} or {@code powershell}. */
    static String script(Description.Cli cli, String shell) {
        Completion c = new Completion(cli);
        return switch (shell) {
            case "bash" -> c.bash();
            case "zsh" -> c.zsh();
            case "fish" -> c.fish();
            case "powershell" -> c.powershell();
            default -> throw new IllegalArgumentException(shell);
        };
    }

    /** What the value of an option is: {@code enum <values>}, {@code site}, {@code file}, {@code text}, or null. */
    private static String kind(Description.Opt o) {
        if (o.type().equals("flag")) {
            return null;
        }
        if (o.names().contains("--site")) {
            return "site";
        }
        if (!o.values().isEmpty()) {
            return "enum " + String.join(" ", o.values());
        }
        String label = o.label() == null ? "" : o.label();
        return label.endsWith("DIR") || label.endsWith("FILE") ? "file" : "text";
    }

    /** What a positional parameter is: {@code point}, {@code file}, or null. */
    private static String positional(Description.Param p) {
        String label = p.label();
        if (label.startsWith("POINT")) {
            return "point";
        }
        return label.equals("DIR") || label.endsWith("FILE") ? "file" : null;
    }

    private static List<String> names(List<Description.Opt> options) {
        List<String> names = new ArrayList<>();
        options.forEach(o -> names.addAll(o.names()));
        return names;
    }

    private static String summary(String description) {
        String s = description == null ? "" : description.strip();
        int end = s.indexOf(". ");
        if (end > 0) {
            s = s.substring(0, end);
        }
        if (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.length() > 90 ? s.substring(0, 89) + "…" : s;
    }

    private String bash() {
        StringBuilder b = new StringBuilder();
        b.append("# bash completion for modbus, written by 'modbus completion bash'.\n")
                .append("# Load it in this shell: source <(modbus completion bash)\n\n");
        b.append("_modbus_subcommands() {\n    case \"$1\" in\n");
        for (Node n : nodes) {
            if (!n.command().commands().isEmpty()) {
                b.append("        \"").append(n.path()).append("\") echo \"")
                        .append(String.join(" ", n.command().commands().stream().map(Description.Command::name)
                                .toList())).append("\" ;;\n");
            }
        }
        b.append("    esac\n}\n\n_modbus_options() {\n    case \"$1\" in\n");
        for (Node n : nodes) {
            if (!n.path().isEmpty()) {
                b.append("        \"").append(n.path()).append("\") echo \"")
                        .append(String.join(" ", names(n.command().options()))).append("\" ;;\n");
            }
        }
        b.append("    esac\n}\n\n_modbus_value() {\n    case \"$1|$2\" in\n");
        for (Node n : nodes) {
            if (n.path().isEmpty()) {
                continue;
            }
            for (Description.Opt o : n.command().options()) {
                String kind = kind(o);
                for (String name : kind == null ? List.<String>of() : o.names()) {
                    b.append("        \"").append(n.path()).append('|').append(name).append("\") echo \"")
                            .append(kind).append("\" ;;\n");
                }
            }
        }
        for (Description.Opt o : globals) {
            String kind = kind(o);
            for (String name : kind == null ? List.<String>of() : o.names()) {
                b.append("        *\"|").append(name).append("\") echo \"").append(kind).append("\" ;;\n");
            }
        }
        b.append("    esac\n}\n\n_modbus_positional() {\n    case \"$1|$2\" in\n");
        for (Node n : nodes) {
            List<Description.Param> params = n.command().parameters();
            for (int i = 0; i < params.size(); i++) {
                String kind = positional(params.get(i));
                if (kind != null) {
                    String index = params.get(i).arity().endsWith("*") ? "*" : String.valueOf(i);
                    b.append("        \"").append(n.path()).append('|').append(index.equals("*") ? "\"*)" : index
                            + "\")").append(" echo ").append(kind).append(" ;;\n");
                }
            }
        }
        b.append("    esac\n}\n\n");
        b.append("_modbus() {\n")
                .append("    local cur=\"${COMP_WORDS[COMP_CWORD]}\" prev=\"\" path=\"\" site=\"\" w kind subs i=1\n")
                .append("    local -a positional=()\n")
                .append("    local global=\"").append(String.join(" ", names(globals))).append("\"\n")
                .append("    if [ \"$COMP_CWORD\" -gt 1 ]; then prev=\"${COMP_WORDS[COMP_CWORD-1]}\"; fi\n")
                .append("    while [ \"$i\" -lt \"$COMP_CWORD\" ]; do\n")
                .append("        w=\"${COMP_WORDS[i]}\"\n")
                .append("        case \"$w\" in\n")
                .append("            -*)\n")
                .append("                if [ \"$w\" = \"--site\" ]; then site=\"${COMP_WORDS[i+1]}\"; fi\n")
                .append("                if [ -n \"$(_modbus_value \"$path\" \"$w\")\" ]; then i=$((i + 1)); fi ;;\n")
                .append("            *)\n")
                .append("                subs=\" $(_modbus_subcommands \"$path\") \"\n")
                .append("                case \"$subs\" in\n")
                .append("                    *\" $w \"*) path=\"${path:+$path }$w\" ;;\n")
                .append("                    *) positional+=(\"$w\") ;;\n")
                .append("                esac ;;\n")
                .append("        esac\n")
                .append("        i=$((i + 1))\n")
                .append("    done\n")
                .append("    kind=\"$(_modbus_value \"$path\" \"$prev\")\"\n")
                .append("    case \"$prev\" in -*) if [ -n \"$kind\" ]; then\n")
                .append("        case \"$kind\" in\n")
                .append("            enum\\ *) COMPREPLY=($(compgen -W \"${kind#enum }\" -- \"$cur\")) ;;\n")
                .append("            site) COMPREPLY=($(compgen -W \"$(modbus __complete sites 2>/dev/null)\" -- "
                        + "\"$cur\")) ;;\n")
                .append("            file) COMPREPLY=($(compgen -f -- \"$cur\")) ;;\n")
                .append("            *) COMPREPLY=() ;;\n")
                .append("        esac\n")
                .append("        return 0\n")
                .append("    fi ;; esac\n")
                .append("    case \"$cur\" in -*)\n")
                .append("        COMPREPLY=($(compgen -W \"$(_modbus_options \"$path\") $global\" -- \"$cur\"))\n")
                .append("        return 0 ;;\n")
                .append("    esac\n")
                .append("    subs=\"$(_modbus_subcommands \"$path\")\"\n")
                .append("    if [ -n \"$subs\" ]; then COMPREPLY=($(compgen -W \"$subs\" -- \"$cur\")); return 0; fi\n")
                .append("    case \"$(_modbus_positional \"$path\" \"${#positional[@]}\")\" in\n")
                .append("        point) COMPREPLY=($(compgen -W \"$(modbus ${site:+--site \"$site\"} __complete "
                        + "points 2>/dev/null)\" -- \"$cur\")) ;;\n")
                .append("        file) COMPREPLY=($(compgen -f -- \"$cur\")) ;;\n")
                .append("        *) COMPREPLY=() ;;\n")
                .append("    esac\n")
                .append("}\n\ncomplete -F _modbus modbus\n");
        return b.toString();
    }

    private String zsh() {
        return "#compdef modbus\n# zsh completion for modbus, written by 'modbus completion zsh'.\n"
                + "# Load it in this shell: source <(modbus completion zsh)\n"
                + "autoload -U +X compinit && compinit\nautoload -U +X bashcompinit && bashcompinit\n\n" + bash();
    }

    private String fish() {
        StringBuilder b = new StringBuilder("# fish completion for modbus, written by 'modbus completion fish'.\n"
                + "# Load it: modbus completion fish > ~/.config/fish/completions/modbus.fish\n"
                + "complete -c modbus -f\n");
        Map<String, List<String>> leaves = new LinkedHashMap<>();
        for (Node n : nodes) {
            List<String> subs = n.command().commands().stream().map(Description.Command::name).toList();
            for (Description.Command sub : n.command().commands()) {
                String condition = n.path().isEmpty() ? "__fish_use_subcommand"
                        : "__fish_seen_subcommand_from " + last(n.path()) + "; and not __fish_seen_subcommand_from "
                                + String.join(" ", subs);
                b.append("complete -c modbus -n ").append(fishQuote(condition)).append(" -a ")
                        .append(fishQuote(sub.name())).append(" -d ").append(fishQuote(summary(sub.description())))
                        .append('\n');
            }
            if (n.path().isEmpty()) {
                continue;
            }
            for (Description.Opt o : n.command().options()) {
                b.append(fishOption("__fish_seen_subcommand_from " + last(n.path()), o));
            }
            for (int i = 0; i < n.command().parameters().size(); i++) {
                String kind = positional(n.command().parameters().get(i));
                if (kind != null && n.command().commands().isEmpty()) {
                    leaves.computeIfAbsent(kind, k -> new ArrayList<>()).add(last(n.path()));
                }
            }
        }
        for (Description.Opt o : globals) {
            b.append(fishOption(null, o));
        }
        leaves.forEach((kind, commands) -> {
            String condition = "__fish_seen_subcommand_from " + String.join(" ", commands.stream().distinct()
                    .toList());
            String values = switch (kind) {
                case "point" -> " -a '(modbus __complete points)'";
                case "file" -> " -F";
                default -> "";
            };
            if (!values.isEmpty()) {
                b.append("complete -c modbus -n ").append(fishQuote(condition)).append(values).append('\n');
            }
        });
        return b.toString();
    }

    private static String fishOption(String condition, Description.Opt o) {
        StringBuilder b = new StringBuilder("complete -c modbus");
        if (condition != null) {
            b.append(" -n ").append(fishQuote(condition));
        }
        for (String name : o.names()) {
            b.append(name.startsWith("--") ? " -l " + name.substring(2) : " -s " + name.substring(1));
        }
        String kind = kind(o);
        if (kind != null) {
            b.append(" -r");
            if (kind.equals("site")) {
                b.append(" -a '(modbus __complete sites)'");
            } else if (kind.startsWith("enum ")) {
                b.append(" -a ").append(fishQuote(kind.substring(5)));
            } else if (kind.equals("file")) {
                b.append(" -F");
            }
        }
        return b.append(" -d ").append(fishQuote(summary(o.description()))).append('\n').toString();
    }

    private static String fishQuote(String text) {
        return "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }

    private static String last(String path) {
        return path.substring(path.lastIndexOf(' ') + 1);
    }

    private String powershell() {
        StringBuilder b = new StringBuilder("# PowerShell completion for modbus, written by 'modbus completion "
                + "powershell'.\n# Load it in this session: modbus completion powershell | Out-String | "
                + "Invoke-Expression\n");
        b.append("Register-ArgumentCompleter -Native -CommandName modbus -ScriptBlock {\n")
                .append("    param($wordToComplete, $commandAst, $cursorPosition)\n")
                .append("    $commands = @{\n");
        for (Node n : nodes) {
            if (!n.command().commands().isEmpty()) {
                b.append("        ").append(psQuote(n.path())).append(" = @(")
                        .append(String.join(", ", n.command().commands().stream().map(c -> psQuote(c.name()))
                                .toList())).append(")\n");
            }
        }
        b.append("    }\n    $options = @{\n");
        for (Node n : nodes) {
            if (!n.path().isEmpty()) {
                b.append("        ").append(psQuote(n.path())).append(" = @(")
                        .append(String.join(", ", names(n.command().options()).stream().map(Completion::psQuote)
                                .toList())).append(")\n");
            }
        }
        b.append("    }\n    $global = @(").append(String.join(", ", names(globals).stream()
                .map(Completion::psQuote).toList())).append(")\n");
        b.append("""
                    $path = ''
                    foreach ($element in ($commandAst.CommandElements | Select-Object -Skip 1)) {
                        if ($element.Extent.EndOffset -ge $cursorPosition) { break }
                        $word = $element.ToString()
                        if ($word -notlike '-*' -and $commands.ContainsKey($path) -and $commands[$path] -contains $word) {
                            $path = ($path + ' ' + $word).Trim()
                        }
                    }
                    if ($wordToComplete -like '-*') {
                        $candidates = @($options[$path]) + $global
                    } elseif ($commands.ContainsKey($path)) {
                        $candidates = $commands[$path]
                    } else {
                        $candidates = @()
                    }
                    $candidates | Where-Object { $_ -and $_ -like "$wordToComplete*" } | ForEach-Object {
                        [System.Management.Automation.CompletionResult]::new($_, $_, 'ParameterValue', $_)
                    }
                }
                """);
        return b.toString();
    }

    private static String psQuote(String text) {
        return "'" + text.replace("'", "''") + "'";
    }
}
