package com.monindo.protocol.modbus.cli.output;

import com.monindo.protocol.modbus.cli.BuildInfo;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** A plain HTML report: no script, no outside file, and every text escaped, also the texts of devices. */
public final class Html {

    private final Markup m = new Markup();

    public Html(String title) {
        m.open("html", "lang", "en").open("head")
                .open("meta", "charset", "utf-8").close()
                .open("meta", "http-equiv", "Content-Security-Policy", "content",
                        "default-src 'none'; style-src 'unsafe-inline'").close()
                .element("title", title)
                .element("style", Brand.get().style()).close().open("body").open("header").open("span", "class", "company")
                .text(Brand.get().name("company")).close().text(" ").open("span", "class", "tool")
                .text(Brand.get().name("tool")).close().close().element("h1", title);
    }

    public Html heading(String text) {
        m.element("h2", text);
        return this;
    }

    public Html paragraph(String text) {
        m.element("p", text);
        return this;
    }

    public Html table(List<String> header, List<List<String>> rows) {
        m.open("table").open("tr");
        header.forEach(h -> m.open("th", "scope", "col").text(h).close());
        m.close();
        for (List<String> row : rows) {
            m.open("tr");
            row.forEach(c -> m.element("td", c));
            m.close();
        }
        m.close();
        return this;
    }

    /** Ends the document. Call it once. */
    public String render() {
        Brand b = Brand.get();
        m.element("footer", b.name("company") + " " + b.name("tool") + " " + BuildInfo.load().cli() + ", "
                + Instant.now().truncatedTo(ChronoUnit.SECONDS) + ". " + b.name("licence"));
        return "<!DOCTYPE html>\n" + m.close().close().render();
    }
}
