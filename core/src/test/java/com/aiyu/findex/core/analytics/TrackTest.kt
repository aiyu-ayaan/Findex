package com.aiyu.findex.core.analytics

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackTest {
    @Test fun screenNameCarriesNoArguments() {
        assertEquals("PdfViewer", Track.screenName("com.aiyu.findex.ui.navigation.PdfViewerRoute/{path}"))
        assertEquals("Explorer", Track.screenName("com.aiyu.findex.ui.navigation.ExplorerRoute?path={path}"))
        assertEquals("Settings", Track.screenName("com.aiyu.findex.ui.navigation.SettingsRoute"))
    }
}
