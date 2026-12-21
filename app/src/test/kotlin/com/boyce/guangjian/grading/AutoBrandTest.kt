package com.boyce.guangjian.grading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class AutoBrandTest {
    @Test fun manufacturerDoesNotReplaceOrChangeModel() {
        val info = formatPhotoInfo(model = "  ", make = "  NIKON CORPORATION  ")
        assertEquals(PhotoInfo(make = "NIKON CORPORATION"), info)
        assertEquals("nikon", info.detectBrand()?.id)
        assertEquals(PhotoInfo(camera = "Z 8", make = "Nikon"),
            formatPhotoInfo(model = " Z 8 ", make = " Nikon "))
    }

    @Test fun allTemplatesAreRecognizedByManufacturer() {
        for (brand in cameras + phones) {
            for (make in listOf(brand.id, brand.name, brand.zh)) {
                assertSame(brand, PhotoInfo(camera = "Unknown", make = " ${make.uppercase()} ").detectBrand(), make)
            }
        }
    }

    @Test fun recognizesCameraModelsWithoutManufacturer() {
        val models = mapOf(
            "canon" to listOf("EOS R5 Mark II", "PowerShot G7 X"),
            "sony" to listOf("ILCE-7RM5", "DSC-RX100M7", "ZV-E10"),
            "nikon" to listOf("Z 6_2", "D850", "NIKON Z 8"),
            "fujifilm" to listOf("X-T5", "X100VI", "GFX100S II"),
            "panasonic" to listOf("DC-S5M2", "DMC-GX85", "LUMIX S5"),
            "olympus" to listOf("E-M1MarkIII", "OM-1 Mark II"),
            "leica" to listOf("LEICA Q3", "Leica M11"),
            "ricoh" to listOf("GR IIIx", "RICOH GR III"),
            "hasselblad" to listOf("X2D 100C", "X1D-50c"),
            "dji" to listOf("FC3582", "Osmo Pocket 3"),
            "insta360" to listOf("Insta360 X4", "Insta 360 GO 3")
        )
        for ((id, examples) in models) {
            for (model in examples) assertEquals(id, PhotoInfo(camera = model).detectBrand()?.id, model)
        }
    }

    @Test fun xiaomiAndSubBrandsWorkWithEitherExifField() {
        for (name in listOf("Xiaomi", "REDMI", "pOcO", "小米", "红米")) {
            assertEquals("xiaomi", PhotoInfo(make = name).detectBrand()?.id, name)
            assertEquals("xiaomi", PhotoInfo(camera = name).detectBrand()?.id, name)
        }
        for (model in listOf(" Xiaomi 15 Ultra ", "Redmi Note 13 Pro", "POCO F6", "Mi 11 Ultra", "25010PN30G")) {
            assertEquals("xiaomi", PhotoInfo(camera = model, make = "Leica").detectBrand()?.id, model)
        }
    }

    @Test fun specificModelsTakePrecedenceOverManufacturerOrLensBrand() {
        assertEquals("iqoo", PhotoInfo(camera = "iQOO 13", make = "vivo").detectBrand()?.id)
        assertEquals("oneplus", PhotoInfo(camera = "OnePlus 12", make = "OPPO").detectBrand()?.id)
        assertEquals("honor", PhotoInfo(camera = "HONOR Magic6 Pro", make = "HUAWEI").detectBrand()?.id)
        assertEquals("apple", PhotoInfo(camera = "iPhone 16 Pro", make = "Sony").detectBrand()?.id)
        assertEquals("samsung", PhotoInfo(camera = "SM-S928B", make = "Apple").detectBrand()?.id)
        assertEquals("sony", PhotoInfo(camera = "ILCE-7M4", make = "Canon").detectBrand()?.id)
        assertEquals("oppo", PhotoInfo(camera = "OPPO Find X7 Ultra Hasselblad").detectBrand()?.id)
        assertEquals("olympus", PhotoInfo(make = "OM Digital Solutions Corporation").detectBrand()?.id)
    }

    @Test fun overlappingShortModelsRespectManufacturer() {
        assertEquals("iqoo", PhotoInfo(camera = "Z9", make = "iQOO").detectBrand()?.id)
        assertEquals("vivo", PhotoInfo(camera = "X100s", make = "vivo").detectBrand()?.id)
        assertEquals("nikon", PhotoInfo(camera = "Z9").detectBrand()?.id)
        assertEquals("leica", PhotoInfo(camera = "Q3").detectBrand()?.id)
        assertNull(PhotoInfo(camera = "Z9 Pro").detectBrand())
    }

    @Test fun ambiguousTextAndEmbeddedNamesStayUnknown() {
        for (value in listOf("", "  ", "15 Ultra", "Mini 4", "Pro Max", "X100 Pro", "Pixel 9",
            "pineapple", "Canonized", "opportunity", "SonyEricsson", "Pocono", "made with Leica",
            "not-xiaomi", "ILCE-test", "SM-unknown", "DC-12", "GRAND", "EOSin")) {
            assertNull(PhotoInfo(camera = value, make = value).detectBrand(), value)
        }
    }
}
