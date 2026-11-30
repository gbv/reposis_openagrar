/*
 * This file is part of ***  M y C o R e  ***
 * See https://www.mycore.de/ for details.
 *
 * MyCoRe is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * MyCoRe is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with MyCoRe.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.mycore.openagrar.xsl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.StringReader;
import java.net.URL;
import java.util.List;

import javax.xml.transform.Source;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamSource;

import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.jdom2.filter.Filters;
import org.jdom2.transform.JDOMResult;
import org.jdom2.xpath.XPathFactory;
import org.junit.Test;

/**
 * Tests the OpenAgrar override of {@code xsl/mods-enhancer.xsl}, which is the base of the MODS export and all
 * exports built on top of it (e.g. {@code mods2csv}).
 * <p>
 * The stylesheet runs with Xalan, like {@code MCR.ContentTransformer.mods}. MyCoRe URI schemes are replaced by a
 * small resolver: {@code crypt:decrypt:} returns the value with a {@value #DECRYPTED} prefix and
 * {@code str.tokenize.xsl} (part of mir-module, not on the test classpath) is an empty stylesheet.
 */
public class OAModsEnhancerTest {

    private static final String DECRYPTED = "decrypted:";

    private static final Namespace MODS = Namespace.getNamespace("mods", "http://www.loc.gov/mods/v3");

    private static final String XSL_NS = "xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\"";

    /** Same entry point as {@code xsl/mods2mods.xsl} of mycore-mods. */
    private static final String MODS2MODS = "<xsl:stylesheet version=\"1.0\" " + XSL_NS + ">"
        + "<xsl:include href=\"mods-enhancer.xsl\"/>"
        + "<xsl:template match=\"/mycoreobject\"><xsl:apply-templates select=\".\" mode=\"mods\"/></xsl:template>"
        + "</xsl:stylesheet>";

    /** A stylesheet that includes mods-enhancer.xsl but processes its input with the built-in default rules. */
    private static final String DEFAULT_MODE = "<xsl:stylesheet version=\"1.0\" " + XSL_NS + ">"
        + "<xsl:include href=\"mods-enhancer.xsl\"/>"
        + "<xsl:template match=\"/\"><out><xsl:apply-templates/></out></xsl:template>"
        + "</xsl:stylesheet>";

    private static final String METRICS = "<mods:extension type=\"metrics\">"
        + "<journalMetrics>"
        + "<metric type=\"SNIP\"><value year=\"1999\">0.478</value><value year=\"2000\">0.583</value></metric>"
        + "<metric type=\"SJR\"><value year=\"1999\">0.382</value></metric>"
        + "<metric type=\"JCR\"><value year=\"1997\">LeXyro++wzWQgMZBy74JZA==</value></metric>"
        + "</journalMetrics>"
        + "</mods:extension>";

    /** The structure of journal metrics must survive the MODS export, JCR values are decrypted. */
    @Test
    public void keepsJournalMetrics() throws Exception {
        Element mods = mods2mods(METRICS);

        Element journalMetrics = single(mods, "mods:extension[@type='metrics']/journalMetrics");
        assertEquals(3, journalMetrics.getChildren("metric").size());

        List<Element> snip = all(journalMetrics, "metric[@type='SNIP']/value");
        assertEquals(2, snip.size());
        assertEquals("1999", snip.get(0).getAttributeValue("year"));
        assertEquals("0.478", snip.get(0).getText());
        assertEquals("2000", snip.get(1).getAttributeValue("year"));
        assertEquals("0.583", snip.get(1).getText());

        Element sjr = single(journalMetrics, "metric[@type='SJR']/value");
        assertEquals("1999", sjr.getAttributeValue("year"));
        assertEquals("0.382", sjr.getText());

        Element jcr = single(journalMetrics, "metric[@type='JCR']/value");
        assertEquals("1997", jcr.getAttributeValue("year"));
        assertEquals(DECRYPTED + "LeXyro++wzWQgMZBy74JZA==", jcr.getText());
    }

    /** Any other foreign content of mods:extension is copied unchanged, including attributes and nesting. */
    @Test
    public void copiesOtherExtensionContent() throws Exception {
        Element mods = mods2mods("<mods:extension type=\"other\" displayLabel=\"x\">"
            + "<a key=\"1\"><b>text</b><c/></a></mods:extension>");

        Element extension = single(mods, "mods:extension[@type='other']");
        assertEquals("x", extension.getAttributeValue("displayLabel"));
        Element a = single(extension, "a[@key='1']");
        assertEquals("text", single(a, "b").getText());
        assertNotNull(a.getChild("c"));
    }

    /**
     * mods-enhancer.xsl is included by many export stylesheets, so it must not add templates to the default mode
     * (OA-412). The input is processed by the built-in rules: only text, no copy and no decryption.
     */
    @Test
    public void addsNoDefaultModeTemplates() throws Exception {
        Element out = transform(DEFAULT_MODE, "<journalMetrics><metric type=\"JCR\">"
            + "<value year=\"1997\">secret</value></metric></journalMetrics>").getRootElement();

        assertEquals("out", out.getName());
        assertTrue(out.getChildren().isEmpty());
        assertEquals("secret", out.getText());
    }

    private static Element mods2mods(String modsContent) throws TransformerException {
        String mycoreobject = "<mycoreobject ID=\"openagrar_mods_00000001\"><metadata><def.modsContainer>"
            + "<modsContainer><mods:mods xmlns:mods=\"" + MODS.getURI() + "\">"
            + "<mods:titleInfo><mods:title>Journal</mods:title></mods:titleInfo>" + modsContent
            + "</mods:mods></modsContainer></def.modsContainer></metadata></mycoreobject>";
        Element mods = transform(MODS2MODS, mycoreobject).getRootElement();
        assertEquals("mods", mods.getName());
        assertEquals(MODS, mods.getNamespace());
        return mods;
    }

    private static Document transform(String stylesheet, String input) throws TransformerException {
        TransformerFactory factory = TransformerFactory
            .newInstance("org.apache.xalan.processor.TransformerFactoryImpl", null);
        factory.setURIResolver(OAModsEnhancerTest::resolve);
        Transformer transformer = factory.newTransformer(new StreamSource(new StringReader(stylesheet)));
        JDOMResult result = new JDOMResult();
        transformer.transform(new StreamSource(new StringReader(input)), result);
        return result.getDocument();
    }

    private static Source resolve(String href, String base) throws TransformerException {
        if (href.startsWith("crypt:decrypt:")) {
            String value = href.split(":", 4)[3];
            return new StreamSource(new StringReader("<value>" + DECRYPTED + value + "</value>"));
        }
        if (href.equals("str.tokenize.xsl")) {
            return new StreamSource(new StringReader("<xsl:stylesheet version=\"1.0\" " + XSL_NS + "/>"));
        }
        String resource = href.startsWith("resource:") ? href.substring("resource:".length()) : "xsl/" + href;
        URL url = OAModsEnhancerTest.class.getClassLoader().getResource(resource);
        if (url == null) {
            throw new TransformerException("Could not resolve " + href + " in test.");
        }
        return new StreamSource(url.toExternalForm());
    }

    private static Element single(Element context, String xpath) {
        List<Element> result = all(context, xpath);
        assertEquals("Expected exactly one match for " + xpath, 1, result.size());
        return result.get(0);
    }

    private static List<Element> all(Element context, String xpath) {
        return XPathFactory.instance().compile(xpath, Filters.element(), null, MODS).evaluate(context);
    }
}
