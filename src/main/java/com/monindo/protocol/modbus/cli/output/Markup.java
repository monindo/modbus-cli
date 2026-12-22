package com.monindo.protocol.modbus.cli.output;

import java.io.StringWriter;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * XML and XHTML written by the writer of the JDK, which escapes every text and attribute. Control characters, also
 * those of device texts, are escaped before.
 */
public final class Markup {

    private final StringWriter out = new StringWriter();
    private final XMLStreamWriter writer;

    public Markup() {
        try {
            writer = XMLOutputFactory.newFactory().createXMLStreamWriter(out);
        } catch (XMLStreamException e) {
            throw new IllegalStateException("the JDK has an XML writer", e);
        }
    }

    /** A step of the writer. */
    @FunctionalInterface
    private interface Step {
        void write(XMLStreamWriter w) throws XMLStreamException;
    }

    private Markup step(Step step) {
        try {
            step.write(writer);
            return this;
        } catch (XMLStreamException e) {
            throw new IllegalStateException("writing to memory does not fail", e);
        }
    }

    /** Opens an element, with attributes as name and value pairs. */
    public Markup open(String element, String... attributes) {
        return step(w -> {
            w.writeStartElement(element);
            for (int i = 0; i + 1 < attributes.length; i += 2) {
                w.writeAttribute(attributes[i], Text.oneLine(attributes[i + 1]));
            }
        });
    }

    public Markup text(String text) {
        return step(w -> w.writeCharacters(Text.oneLine(text)));
    }

    public Markup close() {
        return step(XMLStreamWriter::writeEndElement);
    }

    /** An element with a text. */
    public Markup element(String element, String text) {
        return open(element).text(text).close();
    }

    public String render() {
        step(XMLStreamWriter::flush);
        return out.toString() + "\n";
    }
}
