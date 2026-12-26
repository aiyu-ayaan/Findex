package com.aiyu.findex.core.util

import javax.xml.parsers.SAXParserFactory

/** For XML from other people: no document types and nothing loaded from outside. Android's parser lacks some of these switches. */
internal fun secureSaxFactory(): SAXParserFactory = SAXParserFactory.newInstance().apply {
    isNamespaceAware = true
    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
}
