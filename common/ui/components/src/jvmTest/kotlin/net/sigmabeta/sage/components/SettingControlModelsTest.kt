package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingControlModelsTest {
    private data class ValueChanged(val value: Float) : SageAction()
    private data class Stepped(val delta: Int) : SageAction()

    private fun slider(settingId: String = "slider") = SliderListModel(
        settingId = settingId,
        name = "Volume",
        value = 40f,
        valueRange = 0f..100f,
        onValueChange = { ValueChanged(it) },
        sliderContentDescription = "Volume",
    )

    @Test
    fun `slider defaults`() {
        val model = slider("volume")
        assertEquals("volume".hashCode().toLong(), model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertNull(model.valueText)
        assertEquals(0, model.steps)
        assertNull(model.decrease)
        assertNull(model.increase)
        assertEquals(SageAction.Noop, model.onValueChangeFinished)
        assertEquals(ValueChanged(12f), model.onValueChange(12f))
    }

    @Test
    fun `slider rejects negative steps`() {
        val error = assertFailsWith<IllegalArgumentException> { slider().copy(steps = -1) }
        assertTrue(error.message.orEmpty().contains("steps"), error.message)
    }

    @Test
    fun `slider rejects reversed value range`() {
        val error = assertFailsWith<IllegalArgumentException> { slider().copy(valueRange = 10f..0f) }
        assertTrue(error.message.orEmpty().contains("valueRange"), error.message)
    }

    @Test
    fun `step control defaults enabled`() {
        val control = StepControl(action = Stepped(1), contentDescription = "Increase")
        assertEquals(Stepped(1), control.action)
        assertEquals(true, control.enabled)
        assertEquals("Increase", control.contentDescription)
    }

    @Test
    fun `slider carries explicit fields`() {
        val decrease = StepControl(action = Stepped(-1), enabled = false, contentDescription = "Decrease")
        val increase = StepControl(action = Stepped(1), contentDescription = "Increase")
        val model = slider().copy(
            valueText = "40",
            steps = 9,
            decrease = decrease,
            increase = increase,
            onValueChangeFinished = Stepped(0),
        )
        assertEquals("40", model.valueText)
        assertEquals(9, model.steps)
        assertEquals(decrease, model.decrease)
        assertEquals(increase, model.increase)
        assertEquals(Stepped(0), model.onValueChangeFinished)
    }

    @Test
    fun `stepper data id and fields`() {
        val decrease = StepControl(action = Stepped(-1), contentDescription = "Decrease")
        val increase = StepControl(action = Stepped(1), enabled = false, contentDescription = "Increase")
        val model = StepperListModel(
            settingId = "tempo",
            name = "Tempo",
            valueText = "120",
            decrease = decrease,
            increase = increase,
        )
        assertEquals("tempo".hashCode().toLong(), model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals("Tempo", model.name)
        assertEquals("120", model.valueText)
        assertEquals(decrease, model.decrease)
        assertEquals(increase, model.increase)
    }
}
