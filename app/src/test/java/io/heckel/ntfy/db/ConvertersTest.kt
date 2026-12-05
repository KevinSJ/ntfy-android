package io.heckel.ntfy.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConvertersTest {
    private val converters = Converters()

    @Test
    fun toActionList_handlesNullEmptyAndValidJson() {
        assertNull(converters.toActionList(null))
        assertNull(converters.toActionList(""))
        assertNull(converters.toActionList("null"))
        assertEquals(emptyList<Action>(), converters.toActionList("[]"))

        val action = Action(
            id = "a1",
            action = "view",
            label = "Open",
            clear = false,
            url = "https://example.com",
            method = null,
            headers = null,
            body = null,
            intent = null,
            extras = null,
            value = null,
            progress = null,
            error = null
        )
        val json = converters.fromActionList(listOf(action))
        assertEquals(listOf(action), converters.toActionList(json))
    }

    @Test
    fun fromActionList_handlesNullAndEmpty() {
        assertEquals("null", converters.fromActionList(null))
        assertEquals("[]", converters.fromActionList(emptyList()))
    }
}
