package com.ssafy.apseogage.financial.integration.infrastructure.settlementfile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** POI의 객체 그래프를 만들기 전에 압축 해제 크기와 XML 객체 수를 제한한다. */
final class XlsxImportGuard {
	static final int MAX_CELL_TEXT = 32_767;
	static final long MAX_RESOLVED_TEXT = 8L * 1024 * 1024;
	private XlsxImportGuard() {}
	static void check(byte[] content) throws Exception {
		if (content.length < 4 || content[0] != 'P' || content[1] != 'K') throw new IllegalArgumentException("XLSX required");
		var factory = SAXParserFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
		factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
		var reader = factory.newSAXParser().getXMLReader();
		reader.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		reader.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		var counter = new Counter();
		reader.setContentHandler(counter);
		reader.setErrorHandler(counter);
		long expanded = 0;
		var names = new HashSet<String>();
		try (var zip = new ZipInputStream(new ByteArrayInputStream(content))) {
			var buffer = new byte[8192];
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				String name = entry.getName();
				if (!names.add(name) || names.size() > 256) throw new LimitExceeded();
				if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".bin")) throw new IllegalArgumentException("Binary parts are unsupported");
				boolean xml = name.endsWith(".xml") || name.endsWith(".rels");
				try (var out = new ByteArrayOutputStream()) {
					int n;
					while ((n = zip.read(buffer)) != -1) {
						expanded += n;
						if (expanded > 32L * 1024 * 1024) throw new LimitExceeded();
						if (xml) out.write(buffer, 0, n);
					}
					if (xml) reader.parse(new InputSource(new ByteArrayInputStream(out.toByteArray())));
				}
			}
		}
		if (!names.contains("[Content_Types].xml") || !names.contains("xl/workbook.xml")) throw new IllegalArgumentException("XLSX parts required");
	}
	static final class LimitExceeded extends SAXException {}
	private static final class Counter extends DefaultHandler {
		int cells; int rows; int strings; int merges; int depth;
		int cellDepth; int sharedDepth; int cellText; int sharedText;
		@Override public void startElement(String uri, String local, String name, Attributes attributes) throws SAXException {
			if (++depth > 64) throw new LimitExceeded();
			if (local.equals("c")) {
				if (cellDepth != 0) throw new LimitExceeded();
				cellDepth = depth; cellText = 0;
			}
			if (local.equals("si")) {
				if (sharedDepth != 0) throw new LimitExceeded();
				sharedDepth = depth; sharedText = 0;
			}
			if (local.equals("c") && ++cells > 400_000) throw new LimitExceeded();
			if (local.equals("row") && ++rows > 10_100) throw new LimitExceeded();
			if (local.equals("row") && attributes.getValue("r") != null) {
				long row = Long.parseLong(attributes.getValue("r"));
				if (row < 1 || row > 10_100) throw new LimitExceeded();
			}
			if (local.equals("si") && ++strings > 100_000) throw new LimitExceeded();
			if (local.equals("mergeCell") && attributes.getValue("ref") != null) {
				if (++merges > 256) throw new LimitExceeded();
				var range = org.apache.poi.ss.util.CellRangeAddress.valueOf(attributes.getValue("ref"));
				if (range.getLastColumn() >= 128 || range.getLastRow() >= 10_100) throw new LimitExceeded();
			}
			if (local.equals("c") && attributes.getValue("r") != null) {
				var cell = new org.apache.poi.ss.util.CellReference(attributes.getValue("r"));
				if (cell.getCol() >= 128 || cell.getRow() >= 10_100) throw new LimitExceeded();
			}
		}
		@Override public void characters(char[] ch, int start, int length) throws SAXException {
			if (cellDepth != 0 && (cellText += length) > MAX_CELL_TEXT) throw new LimitExceeded();
			if (sharedDepth != 0 && (sharedText += length) > MAX_CELL_TEXT) throw new LimitExceeded();
		}
		@Override public void endElement(String uri, String local, String name) {
			if (depth == cellDepth) cellDepth = 0;
			if (depth == sharedDepth) sharedDepth = 0;
			depth--;
		}
	}
}
