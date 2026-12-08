package dev.vladon.vesna.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchProviderTemplateTest {
    @Test
    fun queryEncodingDoesNotAllowUrlDelimiters() {
        assertEquals("a%20%26%20b%2F%23%3F%2B%21%27%28%29%2A", encodeSearchProviderQuery("a & b/#?+!'()*"))
    }

    @Test
    fun acceptsOnlyWebTemplatesWithAStaticHost() {
        for (template in listOf("https://example.com/search?q=%s", "http://example.com/%s#result", "HTTPS://example.com/?q=%s&again=%s")) {
            assertTrue(template, validSearchProviderTemplate(template))
        }
        for (template in listOf(
            "https://example.com/", "intent://example.com/?q=%s", "https://user:pass@example.com/?q=%s",
            "https://%s.example.com/", "https://example.com:%s/", "https://example.com:65536/?q=%s",
            "https://example.com/\\@evil.test?q=%s", "https://example.com/?q=%s%0d%0aX-Test:evil",
            "https://example.com/?q=%s&other=bad value", "https://example.com/?q=%s&bad=%zz",
        )) {
            assertFalse(template, validSearchProviderTemplate(template))
        }
    }
}
