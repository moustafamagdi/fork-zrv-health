package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Other names a model is sold under, so the car list finds it by the name on the badge. */
class ModelNamesTest {

    @Test
    fun everyOtherNameBelongsToAListedModel() {
        for (make in VehicleCatalog.MAKES) for (m in make.models) for (other in VehicleCatalog.alsoSoldAs(make.name, m.name)) {
            assertEquals("$other (${make.name})", m.name, VehicleCatalog.listedModel(make.name, other))
            // An other name must not be some other model's own name in the list.
            assertTrue(other, make.models.none { it.name.equals(other, ignoreCase = true) })
        }
    }

    @Test
    fun geelyBoyueAndBinyueAreFoundByTheirOtherNames() {
        assertEquals("Atlas / Boyue", VehicleCatalog.listedModel("Geely", "Azkarra"))
        assertEquals("Atlas / Boyue", VehicleCatalog.listedModel("Geely", "boyue pro"))
        assertEquals("Atlas / Boyue", VehicleCatalog.listedModel("Geely", "Atlas / Boyue"))
        assertEquals("Coolray / Binyue", VehicleCatalog.listedModel("Geely", "Binyue Cool"))
        assertNull(VehicleCatalog.listedModel("Geely", "Starray"))
        // Other names count only for their own make.
        assertNull(VehicleCatalog.listedModel("Proton", "Azkarra"))
    }

    @Test
    fun typingFindsTheModel() {
        assertEquals("", VehicleCatalog.modelMatch("Geely", "Atlas / Boyue", "boy"))
        assertEquals("", VehicleCatalog.modelMatch("Geely", "Coolray / Binyue", "Binyue"))
        assertEquals("Azkarra", VehicleCatalog.modelMatch("Geely", "Atlas / Boyue", "azk"))
        assertEquals("Emgrand X7 Sport", VehicleCatalog.modelMatch("Geely", "Atlas / Boyue", "X7"))
        assertEquals("", VehicleCatalog.modelMatch("Geely", "Emgrand", "Emgrand"))
        assertNull(VehicleCatalog.modelMatch("Geely", "Coolray / Binyue", "azk"))
        assertEquals("", VehicleCatalog.modelMatch("Toyota", "Corolla", ""))
    }

    @Test
    fun enginesFollowTheOtherName() {
        val azkarra = VehicleCatalog.engines("Geely", 2020, "Azkarra").map { it.name }
        assertEquals(VehicleCatalog.engines("Geely", 2020, "Atlas / Boyue").map { it.name }, azkarra)
        assertTrue(azkarra.toString(), "1.5 turbo" in azkarra)
        assertTrue("2.0 turbo" in VehicleCatalog.engines("Geely", 2023, "Boyue L").map { it.name })
        assertEquals(listOf("1.5 turbo"), VehicleCatalog.engines("Geely", 2024, "Coolray / Binyue").map { it.name })
    }
}
