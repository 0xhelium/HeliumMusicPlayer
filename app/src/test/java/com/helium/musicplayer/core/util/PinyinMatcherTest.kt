package com.helium.musicplayer.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinMatcherTest {

    @Test
    fun toInitials_convertsCommonChineseNames() {
        assertEquals("zjl", PinyinMatcher.toInitials("周杰伦"))
        assertEquals("zjl", PinyinMatcher.toInitials("周杰倫"))
        assertEquals("qt", PinyinMatcher.toInitials("晴天"))
        assertEquals("cyx", PinyinMatcher.toInitials("陈奕迅"))
        assertEquals("tz", PinyinMatcher.toInitials("陶喆"))
        assertEquals("qhc", PinyinMatcher.toInitials("青花瓷"))
        assertEquals("tfz", PinyinMatcher.toInitials("田馥甄"))
        assertEquals("zly", PinyinMatcher.toInitials("张靓颖"))
    }

    @Test
    fun matches_supportsDirectSubstringAndPinyinInitialsAndMixedText() {
        assertTrue(PinyinMatcher.matches("周杰伦", "zjl"))
        assertTrue(PinyinMatcher.matches("周杰伦", "ZJL"))
        assertTrue(PinyinMatcher.matches("田馥甄", "tfz"))
        assertTrue(PinyinMatcher.matches("张靓颖", "zly"))
        assertTrue(PinyinMatcher.matches("七里香", "qlx"))
        assertTrue(PinyinMatcher.matches("晴天 (Live)", "qt"))
        assertTrue(PinyinMatcher.matches("Jay Chou 周杰伦", "jay"))
        assertTrue(PinyinMatcher.matches("Jay Chou 周杰伦", "zjl"))
        assertTrue(PinyinMatcher.matches("夜曲 - 周杰伦", "yq"))
        assertFalse(PinyinMatcher.matches("晴天", "zjl"))
        assertFalse(PinyinMatcher.matches("", "qt"))
    }

    @Test
    fun firstLetterOf_handlesAsciiAndChinese() {
        assertEquals('z', PinyinMatcher.firstLetterOf('周'))
        assertEquals('q', PinyinMatcher.firstLetterOf('晴'))
        assertEquals('a', PinyinMatcher.firstLetterOf('A'))
        assertEquals('1', PinyinMatcher.firstLetterOf('1'))
        assertEquals(null, PinyinMatcher.firstLetterOf('!'))
    }
}
