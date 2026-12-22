package com.monindo.protocol.modbus.cli.output;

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
                .element("style", "body{font-family:sans-serif;margin:2em}table{border-collapse:collapse;"
                        + "margin-bottom:2em}td,th{border:1px solid #999;padding:4px 8px;text-align:left}")
                .close().open("body").element("h1", title);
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
        return "<!DOCTYPE html>\n" + m.close().close().render();
    }
}
