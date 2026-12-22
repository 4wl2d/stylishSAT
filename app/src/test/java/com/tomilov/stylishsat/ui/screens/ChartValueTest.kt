package com.tomilov.stylishsat.ui.screens

import com.tomilov.stylishsat.domain.ChartData
import com.tomilov.stylishsat.domain.ChartSeries
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartValueTest {
    private fun chart(unit: String, vararg values: Double) =
        ChartData("Sales", "Fruit", "Share", unit, listOf("2018", "2024"), listOf(ChartSeries("Pears", values.toList())))

    @Test fun aValueIsReadWithItsSeriesLabelAndUnit() {
        chart("%", 45.0, 30.5).let { assertEquals("Pears, 2018: 45%", chartValue(it, it.series[0], 0)); assertEquals("Pears, 2024: 30.5%", chartValue(it, it.series[0], 1)) }
        chart("litres", 210.0, 1.0).let { assertEquals("Pears, 2018: 210 litres", chartValue(it, it.series[0], 0)) }
    }

    @Test fun aChartWithoutAUnitEndsAtTheNumber() {
        chart("", 7.0, 8.0).let { assertEquals("Pears, 2018: 7", chartValue(it, it.series[0], 0)) }
    }
}
