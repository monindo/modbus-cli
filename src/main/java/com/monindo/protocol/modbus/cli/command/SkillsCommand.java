package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.BuildInfo;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.skills.Bundle;
import com.monindo.protocol.modbus.cli.skills.Installer;
import com.monindo.protocol.modbus.cli.skills.Manifest;
import com.monindo.protocol.modbus.cli.skills.Skill;
import com.monindo.protocol.modbus.cli.skills.SkillFile;
import com.monindo.protocol.modbus.cli.skills.Target;
import com.monindo.protocol.modbus.cli.skills.Targets;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code modbus skills}: the agent skills that the CLI ships, and their install in the directories of agents. */
@Command(name = "skills", description = "List, show, install, update and remove the agent skills of modbus: "
        + "instructions that teach an AI agent to use this command safely.")
public final class SkillsCommand extends BaseCommand {

    /** The schema of {@code install}, {@code update} and {@code remove}. */
    public static final String SCHEMA = "modbus-cli/skills/1";
    /** The schema of {@code list}. */
    public static final String LIST_SCHEMA = "modbus-cli/skills-list/1";

    private static final List<OutputFormat> OUTPUTS = List.of(OutputFormat.TABLE, OutputFormat.JSON);

    /**
     * Makes the command.
     *
     * @param context the run
     */
    public SkillsCommand(Context context) {
        super(context);
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of(OutputFormat.TABLE);
    }

    @Override
    public String schema() {
        return null;
    }

    @Override
    public Integer call() {
        throw new CliException(ExitCode.USAGE, "modbus skills needs a command: list, show, install, update or remove");
    }

    /** The options that choose the skills directories. */
    public static final class Where {

        @Option(names = "--agent", paramLabel = "AGENT", description = "The agent: claude (.claude/skills), generic "
                + "(.agents/skills, read by several other agents) or auto (the agents found in the project or the home "
                + "directory). Default: auto.")
        String agent;

        @Option(names = "--scope", paramLabel = "SCOPE", description = "project (the Git repository of the working "
                + "directory, else the working directory) or user (the home directory). Default: project.")
        String scope;

        @Option(names = "--dir", paramLabel = "DIR", description = "A skills directory, used in place of --agent and "
                + "--scope.")
        Path dir;

        @Option(names = "--force", description = "Also replace or delete the files that you changed, and the files "
                + "that modbus did not install.")
        boolean force;

        String scope() {
            String s = scope == null ? Targets.PROJECT : scope;
            if (!s.equals(Targets.PROJECT) && !s.equals(Targets.USER)) {
                throw new CliException(ExitCode.USAGE, "--scope must be project or user");
            }
            return s;
        }

        String agent() {
            String a = agent == null ? "auto" : agent;
            if (!a.equals("auto") && Targets.row(a).isEmpty()) {
                throw new CliException(ExitCode.USAGE, "--agent must be claude, generic or auto");
            }
            return a;
        }

        Path base(Context context) {
            return scope().equals(Targets.USER) ? context.host().home()
                    : Targets.projectRoot(context.host().directory());
        }

        /** The directory of {@code --dir}, or of one agent; empty for {@code auto}. */
        Optional<List<Target>> fixed(Context context) {
            if (dir != null) {
                if (agent != null || scope != null) {
                    throw new CliException(ExitCode.USAGE, "--dir goes without --agent and --scope");
                }
                return Optional.of(List.of(new Target("dir", "dir", context.host().directory().resolve(dir))));
            }
            String a = agent();
            if (a.equals("auto")) {
                return Optional.empty();
            }
            return Optional.of(List.of(Targets.target(Targets.row(a).orElseThrow(), scope(), base(context))));
        }
    }

    private static List<String> checkNames(List<String> names, List<Skill> shipped) {
        for (String n : names) {
            if (shipped.stream().noneMatch(s -> s.name().equals(n))) {
                throw new CliException(ExitCode.USAGE, "no skill " + Text.oneLine(n) + ": the skills are "
                        + String.join(", ", shipped.stream().map(Skill::name).toList()));
            }
        }
        return names;
    }

    /** Writes the outcomes, and gives the exit code: 6 when files were kept. */
    private static int report(Context context, String action, List<Installer.Outcome> outcomes) {
        OutputFormat format = context.format("skills " + action, OUTPUTS);
        boolean dryRun = context.options().dryRun();
        boolean kept = outcomes.stream().anyMatch(Installer.Outcome::kept);
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("schema", SCHEMA);
            doc.put("action", action);
            doc.put("dryRun", dryRun);
            doc.put("version", BuildInfo.load().cli());
            List<Object> targets = new ArrayList<>();
            for (Installer.Outcome o : outcomes) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("agent", o.target().agent());
                t.put("scope", o.target().scope());
                t.put("directory", o.target().directory().toString());
                List<Object> files = new ArrayList<>();
                for (Installer.Step s : o.steps()) {
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("path", s.path());
                    f.put("result", s.result().word());
                    files.add(f);
                }
                t.put("files", files);
                targets.add(t);
            }
            doc.put("targets", targets);
            context.println(Json.write(doc, true));
        } else {
            for (Installer.Outcome o : outcomes) {
                context.println((dryRun ? "dry run, nothing changed: " : "") + o.target().agent() + ", "
                        + o.target().scope() + ": " + o.target().directory());
                Table t = new Table("RESULT", "FILE");
                for (Installer.Step s : o.steps()) {
                    t.row(s.result().word(), s.path());
                }
                context.print(t.render());
            }
        }
        if (kept) {
            context.note("some files were kept: you changed them after the install, or modbus did not install them. "
                    + "--force " + (action.equals("remove") ? "deletes" : "replaces") + " them.");
        }
        return kept ? ExitCode.PARTIAL.code() : ExitCode.SUCCESS.code();
    }

    private static CliException failure(IOException e) {
        return new CliException(ExitCode.USAGE, Text.oneLine(e.getMessage()));
    }

    /** {@code modbus skills list}. */
    @Command(name = "list", description = "List the skills of this version of modbus, the agents and their skills "
            + "directories, and the skills already installed in the project and the home directory.")
    public static final class ListSkills extends BaseCommand {

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public ListSkills(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return LIST_SCHEMA;
        }

        @Override
        public Integer call() {
            OutputFormat format = context.format("skills list", OUTPUTS);
            List<Skill> skills = Bundle.skills();
            List<Map<String, Object>> installed = new ArrayList<>();
            Path project = Targets.projectRoot(context.host().directory());
            for (String scope : List.of(Targets.PROJECT, Targets.USER)) {
                Path base = scope.equals(Targets.USER) ? context.host().home() : project;
                for (Target t : Targets.installed(scope, base)) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("agent", t.agent());
                    m.put("scope", scope);
                    m.put("directory", t.directory().toString());
                    try {
                        Manifest mf = Manifest.read(t.directory()).orElseThrow();
                        m.put("version", mf.version());
                        m.put("skills", mf.files().stream().map(e -> Manifest.skillOf(e.path())).distinct().toList());
                        m.put("error", null);
                    } catch (IOException e) {
                        m.put("version", null);
                        m.put("skills", List.of());
                        m.put("error", Text.oneLine(e.getMessage()));
                    }
                    installed.add(m);
                }
            }
            if (format == OutputFormat.JSON) {
                Map<String, Object> doc = new LinkedHashMap<>();
                doc.put("schema", LIST_SCHEMA);
                doc.put("version", BuildInfo.load().cli());
                List<Object> list = new ArrayList<>();
                for (Skill s : skills) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", s.name());
                    m.put("description", s.description());
                    m.put("files", s.files().stream().map(SkillFile::path).toList());
                    list.add(m);
                }
                doc.put("skills", list);
                List<Object> agents = new ArrayList<>();
                for (Targets.Row r : Targets.ROWS) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("agent", r.agent());
                    m.put("directory", r.directory());
                    m.put("readBy", r.readBy());
                    m.put("checked", r.checked());
                    agents.add(m);
                }
                doc.put("agents", agents);
                doc.put("installed", installed);
                context.println(Json.write(doc, true));
            } else {
                Table t = new Table("SKILL", "FILES", "DESCRIPTION");
                for (Skill s : skills) {
                    t.row(s.name(), s.files().size(), s.description());
                }
                context.print(t.render());
                for (Map<String, Object> m : installed) {
                    context.println("installed: " + m.get("agent") + ", " + m.get("scope") + ", " + m.get("directory")
                            + (m.get("error") != null ? ": " + m.get("error")
                            : ", version " + m.get("version") + ": " + String.join(", ", strings(m.get("skills")))));
                }
            }
            return ExitCode.SUCCESS.code();
        }

        private static List<String> strings(Object list) {
            List<String> out = new ArrayList<>();
            for (Object o : (List<?>) list) {
                out.add(String.valueOf(o));
            }
            return out;
        }
    }

    /** {@code modbus skills show}. */
    @Command(name = "show", description = "Print a file of a skill: its SKILL.md, or another file of the skill.")
    public static final class Show extends BaseCommand {

        @Parameters(index = "0", paramLabel = "SKILL", description = "The skill, such as modbus-cli.")
        private String name;

        @Parameters(index = "1", arity = "0..1", paramLabel = "FILE", description = "A file of the skill, such as "
                + "references/objects.md. Default: SKILL.md.")
        private String file;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Show(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return List.of(OutputFormat.TABLE);
        }

        @Override
        public String schema() {
            return null;
        }

        @Override
        public Integer call() {
            List<Skill> shipped = Bundle.skills();
            checkNames(List.of(name), shipped);
            Skill skill = Bundle.skill(name).orElseThrow();
            String path = name + "/" + (file == null ? "SKILL.md" : file);
            SkillFile f = skill.files().stream().filter(s -> s.path().equals(path)).findFirst()
                    .orElseThrow(() -> new CliException(ExitCode.USAGE, "the skill " + name + " has no file "
                            + Text.oneLine(file) + ": its files are " + String.join(", ", skill.files().stream()
                            .map(s -> s.path().substring(name.length() + 1)).toList())));
            context.print(f.text());
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code modbus skills install}. */
    @Command(name = "install", description = "Install skills in the skills directory of an agent. A file that you "
            + "changed, or that modbus did not install, is kept unless --force is given. --dry-run shows the files "
            + "and writes nothing.")
    public static final class Install extends BaseCommand {

        @Parameters(paramLabel = "SKILL", arity = "0..*", description = "The skills to install. Default: all.")
        private List<String> names = new ArrayList<>();

        @Mixin
        private Where where;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Install(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return SCHEMA;
        }

        @Override
        public Integer call() {
            List<Skill> shipped = Bundle.skills();
            checkNames(names, shipped);
            List<Target> targets = where.fixed(context).orElseGet(this::chosen);
            List<Installer.Outcome> outcomes = new ArrayList<>();
            try {
                for (Target t : targets) {
                    outcomes.add(Installer.install(t, shipped, names, BuildInfo.load().cli(), false, where.force,
                            context.options().dryRun()));
                }
            } catch (IOException e) {
                throw failure(e);
            }
            return report(context, "install", outcomes);
        }

        /** {@code --agent auto}: the agents in use; on a terminal, a question for each. */
        private List<Target> chosen() {
            Path base = where.base(context);
            List<Target> found = Targets.found(where.scope(), base);
            if (found.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "no agent found in " + base + " (no .claude, .agents, "
                        + ".github, .gemini, .codex or .cursor directory): give --agent claude or --agent generic");
            }
            if (context.options().yes() || context.options().dryRun()) {
                return found;
            }
            List<Target> chosen = new ArrayList<>();
            for (Target t : found) {
                Optional<Boolean> answer = context.host().confirmer().ask("Install the skills for " + t.agent()
                        + " in " + t.directory() + "?");
                if (answer.isEmpty()) {
                    throw new CliException(ExitCode.USAGE, "with no terminal, give --agent claude, --agent "
                            + "generic, or --yes for every agent found (" + String.join(", ",
                            found.stream().map(Target::agent).toList()) + ")");
                }
                if (answer.get()) {
                    chosen.add(t);
                }
            }
            if (chosen.isEmpty()) {
                throw new CliException(ExitCode.REFUSED, "no agent chosen: nothing was installed");
            }
            return chosen;
        }
    }

    /** {@code modbus skills update}. */
    @Command(name = "update", description = "Update the skills that modbus installed to this version. A file that "
            + "you changed is kept unless --force is given. --dry-run shows the files and writes nothing.")
    public static final class Update extends BaseCommand {

        @Parameters(paramLabel = "SKILL", arity = "0..*", description = "The skills to update. Default: the "
                + "skills installed.")
        private List<String> names = new ArrayList<>();

        @Mixin
        private Where where;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Update(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return SCHEMA;
        }

        @Override
        public Integer call() {
            List<Skill> shipped = Bundle.skills();
            checkNames(names, shipped);
            List<Target> targets = where.fixed(context).orElseGet(() -> installed(context, where));
            List<Installer.Outcome> outcomes = new ArrayList<>();
            try {
                for (Target t : targets) {
                    outcomes.add(Installer.install(t, shipped, names, BuildInfo.load().cli(), true, where.force,
                            context.options().dryRun()));
                }
            } catch (IOException e) {
                throw failure(e);
            }
            return report(context, "update", outcomes);
        }
    }

    /** {@code modbus skills remove}. */
    @Command(name = "remove", description = "Remove the skills that modbus installed. A file that you changed is kept "
            + "unless --force is given; other files are never touched. --dry-run shows the files and deletes nothing.")
    public static final class Remove extends BaseCommand {

        @Parameters(paramLabel = "SKILL", arity = "0..*", description = "The skills to remove. Default: the "
                + "skills installed.")
        private List<String> names = new ArrayList<>();

        @Mixin
        private Where where;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Remove(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return SCHEMA;
        }

        @Override
        public Integer call() {
            List<Target> targets = where.fixed(context).orElseGet(() -> installed(context, where));
            List<Installer.Outcome> outcomes = new ArrayList<>();
            try {
                for (Target t : targets) {
                    outcomes.add(Installer.remove(t, names, where.force, context.options().dryRun()));
                }
            } catch (IOException e) {
                throw failure(e);
            }
            return report(context, "remove", outcomes);
        }
    }

    /** {@code --agent auto} for update and remove: the directories of the scope with a manifest. */
    private static List<Target> installed(Context context, Where where) {
        Path base = where.base(context);
        List<Target> found = Targets.installed(where.scope(), base);
        if (found.isEmpty()) {
            throw new CliException(ExitCode.USAGE, "no skills of modbus are installed in " + base + " ("
                    + where.scope() + " scope): give --dir, or --scope user");
        }
        return found;
    }
}
