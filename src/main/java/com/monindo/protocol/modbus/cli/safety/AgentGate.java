package com.monindo.protocol.modbus.cli.safety;

import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Point;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The gate of the agents: an agent may only write a point that the {@code mcp.writable} list of the site profile
 * names, at the address and unit that the map gives, with a value inside the limits of the entry. Every other change
 * is refused. Immutable.
 */
public final class AgentGate {

    /** The commands that an agent may run through the gate. */
    public static final Set<String> COMMANDS = Set.of("write");

    private final SiteProfile profile;

    /** The gate of a site profile. */
    public AgentGate(SiteProfile profile) {
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    /**
     * Checks one request of a plan.
     *
     * @param c the request
     * @param unit the unit that the map gives for the point of the request
     * @return the reason of the refusal, or empty when an agent may send the request
     */
    public Optional<String> refusal(Change c, int unit) {
        if (!c.service().equals("write") || c.point().isEmpty()) {
            return Optional.of("an agent can only write points of the map");
        }
        String name = c.point().get();
        List<SiteProfile.WriteGrant> grants = profile.agentWrites().stream()
                .filter(g -> g.point().equals(name)).toList();
        if (grants.isEmpty()) {
            return Optional.of("the point '" + Text.escape(name) + "' is not in its mcp.writable list");
        }
        Optional<Point> point = profile.points().stream().filter(p -> p.name().equals(name)).findFirst();
        if (point.isEmpty() || c.table().orElse(null) != point.get().table()
                || c.address().orElse(-1) != point.get().address() || c.after().size() != point.get().length()
                || c.unit() != unit) {
            return Optional.of("the request is not the one of the point '" + Text.escape(name) + "' in the map");
        }
        for (SiteProfile.WriteGrant g : grants) {
            boolean limited = g.min().isPresent() || g.max().isPresent();
            if (!limited || c.value().isPresent()
                    && g.min().map(m -> c.value().get().compareTo(m) >= 0).orElse(true)
                    && g.max().map(m -> c.value().get().compareTo(m) <= 0).orElse(true)) {
                return Optional.empty();
            }
        }
        return Optional.of("the value is outside the min and max of the point '" + Text.escape(name) + "'");
    }
}
