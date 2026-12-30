package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Text;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.composer.Composer;
import org.snakeyaml.engine.v2.events.Event;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.parser.ParserImpl;
import org.snakeyaml.engine.v2.schema.CoreSchema;
import org.snakeyaml.engine.v2.scanner.StreamReader;

/**
 * Reads the YAML files of the CLI (site profiles, points files, the Modbus/SC file) with safe settings: no object
 * construction, no tags other than the standard ones, no duplicate keys, a bound on aliases, on the size and on the
 * nesting. Each failure is a usage error with the file, the line and the column. Scalars are typed by the key that
 * holds them, not by the YAML resolver: {@code port: "47808"} and {@code port: 47808} are the same.
 */
public final class Yaml {

    /** The largest file, in code points. */
    public static final int MAX_CODE_POINTS = 1 << 20;
    /** The deepest nesting of flow collections and of the document tree. */
    public static final int MAX_DEPTH = 32;
    /** The characters of one number at most. */
    public static final int MAX_NUMBER_CHARS = 64;
    /** The largest exponent of a number, positive or negative. */
    public static final int MAX_EXPONENT = 400;

    private static final Set<Tag> STANDARD = Set.of(Tag.STR, Tag.INT, Tag.FLOAT, Tag.BOOL, Tag.NULL, Tag.MAP,
            Tag.SEQ);

    private Yaml() {
    }

    /**
     * Reads a document whose root is a mapping.
     *
     * @param text the YAML text
     * @param file the name of the file, for the messages
     * @return the root mapping; an empty file gives an empty mapping
     * @throws CliException with {@link ExitCode#USAGE} if the text is not valid, is over a bound, or its root is not
     *         a mapping
     */
    public static YamlMap readMap(String text, String file) {
        Node root = parse(text, file);
        if (root == null) {
            return new YamlMap(null, file, 1);
        }
        if (!(root instanceof MappingNode m)) {
            throw error(file, root, "the document must be a mapping of keys and values");
        }
        return new YamlMap(m, file, 1);
    }

    /**
     * Reads a document whose root is a sequence.
     *
     * @param text the YAML text
     * @param file the name of the file, for the messages
     * @return the items; an empty file gives no item
     * @throws CliException with {@link ExitCode#USAGE} if the text is not valid, is over a bound, or its root is not
     *         a sequence
     */
    public static List<YamlValue> readList(String text, String file) {
        Node root = parse(text, file);
        if (root == null) {
            return List.of();
        }
        if (!(root instanceof SequenceNode s)) {
            throw error(file, root, "the document must be a list");
        }
        return items(s, file, 1);
    }

    /**
     * Reads a number of a file. The bounds keep the work on a number small: the digits of {@code 1e999999999} do not
     * fit in the memory.
     *
     * @param text the text of the number
     * @return the number; empty when the text is not a number
     * @throws IllegalArgumentException for a number of more than {@value #MAX_NUMBER_CHARS} characters, or with an
     *         exponent that is not from -{@value #MAX_EXPONENT} to {@value #MAX_EXPONENT}
     */
    public static Optional<BigDecimal> number(String text) {
        if (text.length() > MAX_NUMBER_CHARS) {
            if (text.matches("[-+0-9.eE]+")) {
                throw new IllegalArgumentException("the number has more than " + MAX_NUMBER_CHARS + " characters");
            }
            return Optional.empty();
        }
        BigDecimal number;
        try {
            number = new BigDecimal(text);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (Math.abs((long) number.scale()) > MAX_EXPONENT) {
            throw new IllegalArgumentException("the exponent of the number is not from -" + MAX_EXPONENT + " to "
                    + MAX_EXPONENT);
        }
        return Optional.of(number);
    }

    private static Node parse(String text, String file) {
        if (text.codePointCount(0, text.length()) > MAX_CODE_POINTS) {
            throw new CliException(ExitCode.USAGE, file + ": the file is larger than " + MAX_CODE_POINTS
                    + " characters");
        }
        LoadSettings settings = LoadSettings.builder().setLabel(file).setAllowDuplicateKeys(false)
                .setAllowRecursiveKeys(false).setMaxAliasesForCollections(10).setCodePointLimit(MAX_CODE_POINTS)
                .setAllowNonScalarKeys(false).setParseComments(false).setUseMarks(true).setSchema(new CoreSchema())
                .build();
        try {
            checkNesting(settings, text, file);
            return new Composer(settings, new ParserImpl(settings, new StreamReader(settings, text))).getSingleNode()
                    .orElse(null);
        } catch (YamlEngineException e) {
            throw new CliException(ExitCode.USAGE, file + ": not valid YAML: " + Text.oneLine(e.getMessage()));
        }
    }

    /**
     * Refuses a document whose collections nest deeper than {@value #MAX_DEPTH}. It reads the events of the parser,
     * which does not recurse, before the composer, which does.
     */
    static void checkNesting(LoadSettings settings, String text, String file) {
        ParserImpl parser = new ParserImpl(settings, new StreamReader(settings, text));
        int depth = 0;
        while (parser.hasNext()) {
            Event e = parser.next();
            switch (e.getEventId()) {
                case MappingStart, SequenceStart -> {
                    if (++depth > MAX_DEPTH) {
                        throw new CliException(ExitCode.USAGE, e.getStartMark().map(m -> file + ":" + (m.getLine() + 1)
                                + ":" + (m.getColumn() + 1)).orElse(file) + ": the nesting is deeper than " + MAX_DEPTH);
                    }
                }
                case MappingEnd, SequenceEnd -> depth--;
                default -> {
                    // no nesting
                }
            }
        }
    }

    static CliException error(String file, Node node, String message) {
        return new CliException(ExitCode.USAGE, where(file, node) + ": " + message);
    }

    static String where(String file, Node node) {
        Optional<Mark> m = node == null ? Optional.empty() : node.getStartMark();
        return m.map(mark -> file + ":" + (mark.getLine() + 1) + ":" + (mark.getColumn() + 1)).orElse(file);
    }

    static List<YamlValue> items(SequenceNode s, String file, int depth) {
        checkDepth(s, file, depth);
        List<YamlValue> out = new ArrayList<>();
        for (Node n : s.getValue()) {
            out.add(new YamlValue(n, file, depth + 1));
        }
        return out;
    }

    static void checkDepth(Node node, String file, int depth) {
        if (depth > MAX_DEPTH) {
            throw error(file, node, "the nesting is deeper than " + MAX_DEPTH);
        }
        if (!STANDARD.contains(node.getTag())) {
            throw error(file, node, "tags are not allowed");
        }
    }

    /** One value of a document: a scalar, a mapping or a list. */
    public static final class YamlValue {
        private final Node node;
        private final String file;
        private final int depth;

        YamlValue(Node node, String file, int depth) {
            this.node = node;
            this.file = file;
            this.depth = depth;
            checkDepth(node, file, depth);
        }

        /** Where the value is: {@code file:line:column}. */
        public String where() {
            return Yaml.where(file, node);
        }

        /** A usage error at this value. */
        public CliException error(String message) {
            return Yaml.error(file, node, message);
        }

        /** Whether the value is a mapping. */
        public boolean isMap() {
            return node instanceof MappingNode;
        }

        /** The value as text. */
        public String text() {
            if (node instanceof ScalarNode s && !s.getTag().equals(Tag.NULL)) {
                return s.getValue();
            }
            throw error("expected a text value");
        }

        /** The value as a mapping. */
        public YamlMap map() {
            if (node instanceof MappingNode m) {
                return new YamlMap(m, file, depth);
            }
            throw error("expected a mapping of keys and values");
        }

        /** The value as a list; a scalar gives a list of one item. */
        public List<YamlValue> list() {
            if (node instanceof SequenceNode s) {
                return items(s, file, depth);
            }
            return List.of(this);
        }
    }

    /**
     * A mapping of a document. Each getter marks its key as known; {@link #noOtherKeys()} refuses the keys that no
     * getter asked for. Not thread-safe.
     */
    public static final class YamlMap {
        private final Map<String, Node> values = new LinkedHashMap<>();
        private final Map<String, Node> keys = new LinkedHashMap<>();
        private final Set<String> known = new LinkedHashSet<>();
        private final String file;
        private final int depth;
        private final Node node;

        YamlMap(MappingNode m, String file, int depth) {
            this.file = file;
            this.depth = depth;
            this.node = m;
            if (m != null) {
                checkDepth(m, file, depth);
                for (NodeTuple t : m.getValue()) {
                    if (!(t.getKeyNode() instanceof ScalarNode k)) {
                        throw Yaml.error(file, t.getKeyNode(), "a key must be a text");
                    }
                    if (values.put(k.getValue(), t.getValueNode()) != null) {
                        throw Yaml.error(file, k, "the key '" + Text.escape(k.getValue()) + "' is given twice");
                    }
                    keys.put(k.getValue(), k);
                }
            }
        }

        /** A usage error at this mapping. */
        public CliException error(String message) {
            return Yaml.error(file, node, message);
        }

        /** Where the mapping is: {@code file:line:column}, or the file of an empty document. */
        public String where() {
            return node == null ? file : Yaml.where(file, node);
        }

        /** Whether the mapping has the key. */
        public boolean has(String key) {
            known.add(key);
            Node v = values.get(key);
            return v != null && !(v instanceof ScalarNode s && s.getTag().equals(Tag.NULL));
        }

        /** The value of a key. */
        public Optional<YamlValue> value(String key) {
            return has(key) ? Optional.of(new YamlValue(values.get(key), file, depth + 1)) : Optional.empty();
        }

        /** The text of a key. */
        public Optional<String> text(String key) {
            return value(key).map(YamlValue::text);
        }

        /** The mapping of a key. */
        public Optional<YamlMap> map(String key) {
            return value(key).map(YamlValue::map);
        }

        /** The list of a key; a single value gives a list of one item. */
        public List<YamlValue> list(String key) {
            return value(key).map(YamlValue::list).orElse(List.of());
        }

        /** A boolean: {@code true} or {@code false}. */
        public Optional<Boolean> bool(String key) {
            Optional<YamlValue> v = value(key);
            if (v.isEmpty()) {
                return Optional.empty();
            }
            return switch (v.get().text()) {
                case "true" -> Optional.of(Boolean.TRUE);
                case "false" -> Optional.of(Boolean.FALSE);
                default -> throw v.get().error(key + ": expected true or false");
            };
        }

        /** An integer in a range. */
        public OptionalInt integer(String key, int min, int max) {
            Optional<YamlValue> v = value(key);
            if (v.isEmpty()) {
                return OptionalInt.empty();
            }
            try {
                int n = Integer.parseInt(v.get().text());
                if (n >= min && n <= max) {
                    return OptionalInt.of(n);
                }
            } catch (NumberFormatException e) {
                // reported below
            }
            throw v.get().error(key + ": expected an integer from " + min + " to " + max);
        }

        /** A number, within the bounds of {@link Yaml#number}. */
        public Optional<BigDecimal> decimal(String key) {
            Optional<YamlValue> v = value(key);
            if (v.isEmpty()) {
                return Optional.empty();
            }
            Optional<BigDecimal> number;
            try {
                number = number(v.get().text());
            } catch (IllegalArgumentException e) {
                throw v.get().error(key + ": " + e.getMessage());
            }
            return Optional.of(number.orElseThrow(() -> v.get().error(key + ": expected a number")));
        }

        /** The keys of the mapping, in the order of the file. */
        public Set<String> keys() {
            return values.keySet();
        }

        /**
         * Refuses the keys that no getter asked for.
         *
         * @throws CliException with {@link ExitCode#USAGE} for the first unknown key
         */
        public void noOtherKeys() {
            for (Map.Entry<String, Node> e : keys.entrySet()) {
                if (!known.contains(e.getKey())) {
                    throw Yaml.error(file, e.getValue(), "unknown key '" + Text.escape(e.getKey()) + "'");
                }
            }
        }
    }
}
