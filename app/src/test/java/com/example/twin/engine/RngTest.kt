package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class RngTest {

    @Test
    fun `mulberry32 matches golden values for seed 1`() {
        val rng = Rng(1)
        assertEquals(0.6270739405881613, rng.nextDouble(), 1e-12)
        assertEquals(0.002735721180215478, rng.nextDouble(), 1e-12)
        assertEquals(0.5274470399599522, rng.nextDouble(), 1e-12)
    }

    @Test
    fun `mulberry32 matches golden values for seed 42`() {
        val rng = Rng(42)
        assertEquals(0.6011037519201636, rng.nextDouble(), 1e-12)
        assertEquals(0.44829055899754167, rng.nextDouble(), 1e-12)
        assertEquals(0.8524657934904099, rng.nextDouble(), 1e-12)
    }

    @Test
    fun `mulberry32 matches golden values for seed 123456789`() {
        val rng = Rng(123456789)
        assertEquals(0.2577907438389957, rng.nextDouble(), 1e-12)
        assertEquals(0.9707721115555614, rng.nextDouble(), 1e-12)
        assertEquals(0.7853280142880976, rng.nextDouble(), 1e-12)
    }
}
