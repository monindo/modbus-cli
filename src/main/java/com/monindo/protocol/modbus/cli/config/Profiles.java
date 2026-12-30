package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The site profiles of a configuration directory: {@code sites/<name>.yaml}, and the name of the default site in
 * {@code default-site}. Not thread-safe.
 */
public final class Profiles {

    /** The file that names the default site. */
    public static final String DEFAULT_FILE = "default-site";

    private final Dirs dirs;

    /**
     * The profiles of a configuration directory.
     *
     * @param dirs the directories of the CLI
     */
    public Profiles(Dirs dirs) {
        this.dirs = Objects.requireNonNull(dirs, "dirs");
    }

    /**
     * The file of a profile.
     *
     * @param name the name of the profile
     * @return the file
     * @throws CliException with {@link ExitCode#USAGE} if the name is not a valid profile name
     */
    public Path file(String name) {
        if (!SiteProfile.NAME.matcher(name).matches()) {
            throw new CliException(ExitCode.USAGE, "'" + Text.escape(name) + "' is not a site name: use letters, "
                    + "digits, '.', '-' and '_', at most 64 characters");
        }
        return dirs.sites().resolve(name + ".yaml");
    }

    /**
     * Reads a profile.
     *
     * @param name the name of the profile
     * @return the profile
     * @throws CliException with {@link ExitCode#USAGE} if the profile does not exist or is not valid, with
     *         {@link ExitCode#INTERNAL} if it cannot be read
     */
    public SiteProfile load(String name) {
        Path file = file(name);
        String text;
        try {
            text = SecureFiles.read(file, Limits.MAX_CONFIG_BYTES);
        } catch (NoSuchFileException e) {
            throw new CliException(ExitCode.USAGE, "no site profile '" + name + "': 'modbus site list' shows them, "
                    + "'modbus site add' makes one");
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, file + ": cannot be read: " + SecureFiles.reason(e));
        }
        SiteProfile profile = SiteProfile.parse(name, text, file.toString());
        // The point map that "map import" wrote for this site.
        Path imported = pointsFile(name);
        if (Files.isRegularFile(imported)) {
            profile = profile.withPoints(SiteProfile.points(imported));
        }
        return profile;
    }

    /**
     * What a list of sites shows of a profile. It reads the profile only in part: opening the site checks the rest.
     *
     * @param description the description, or empty
     * @param problem why the file cannot be read, or empty
     */
    public record Head(String name, Optional<String> description, Optional<String> problem) {
    }

    /** The head of a profile, without its point map. */
    public Head head(String name) {
        Path file = file(name);
        try {
            return new Head(name, Yaml.readMap(SecureFiles.read(file, Limits.MAX_CONFIG_BYTES), file.toString())
                    .text("description").filter(d -> SiteProfile.descriptionProblem(d) == null), Optional.empty());
        } catch (IOException e) {
            return new Head(name, Optional.empty(), Optional.of(SecureFiles.reason(e)));
        } catch (CliException e) {
            return new Head(name, Optional.empty(), Optional.of(Text.oneLine(e.getMessage())));
        }
    }

    /** The file of the point map that {@code map import} writes for a site. */
    public Path pointsFile(String name) {
        file(name);
        return dirs.sites().resolve(name + ".points.csv");
    }

    /**
     * The name of the default site, from {@code default-site}.
     *
     * @return the name, or empty when no default is set
     */
    public Optional<String> defaultSite() {
        Path file = dirs.config().resolve(DEFAULT_FILE);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            String name = SecureFiles.read(file, 1024).strip();
            if (!name.isEmpty() && !SiteProfile.NAME.matcher(name).matches()) {
                throw new CliException(ExitCode.USAGE, file + " does not hold a site name: run 'modbus site use "
                        + "<name>' again");
            }
            return name.isEmpty() ? Optional.empty() : Optional.of(name);
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, file + ": cannot be read: " + SecureFiles.reason(e));
        }
    }

    /**
     * Sets the default site.
     *
     * @param name the name of an existing profile, or empty to remove the default
     * @throws IOException if the file cannot be written
     */
    public void setDefault(Optional<String> name) throws IOException {
        Path file = dirs.config().resolve(DEFAULT_FILE);
        if (name.isEmpty()) {
            Files.deleteIfExists(file);
        } else {
            SecureFiles.write(file, name.get() + "\n");
        }
    }

    /**
     * The names of the profiles, sorted.
     *
     * @return the names
     * @throws IOException if the directory cannot be read
     */
    public List<String> names() throws IOException {
        List<String> names = new ArrayList<>();
        if (!Files.isDirectory(dirs.sites())) {
            return names;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dirs.sites(), "*.yaml")) {
            for (Path f : files) {
                String n = String.valueOf(f.getFileName());
                n = n.substring(0, n.length() - ".yaml".length());
                if (SiteProfile.NAME.matcher(n).matches()) {
                    names.add(n);
                }
            }
        }
        names.sort(null);
        return names;
    }
}
