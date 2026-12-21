package com.boyce.guangjian.grading

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

class BrandAssetsTest {
    @Test fun templatesAreUniqueAndFitPresetLimits() {
        assertEquals(11, cameras.size)
        assertEquals(10, phones.size)
        val ids = (cameras + phones).map { it.id }
        assertEquals(21, ids.distinct().size)
        val dir = File("src/main/assets/brands/png")
        assertEquals(ids.toSet(), dir.listFiles()!!.filter { it.extension == "png" }.map { it.nameWithoutExtension }.toSet())
        ids.forEach { id ->
            val file = File(dir, "$id.png")
            val image = ImageIO.read(file)
            assertTrue(image.colorModel.hasAlpha(), id)
            for (y in listOf(0, image.height - 1)) {
                assertTrue((0 until image.width).all { image.getRGB(it, y) ushr 24 == 0 }, id)
            }
            assertTrue(maxOf(image.width, image.height) <= 1200, id)
            assertTrue(file.length() < 6 * 1024 * 1024, id)
        }
    }

    @Test fun badgeLettersAreOpaqueWhiteWithTransparentSurroundings() {
        for (id in listOf("leica", "xiaomi")) {
            val image = ImageIO.read(File("src/main/assets/brands/png/$id.png"))
            val w = image.width
            val h = image.height
            var white = 0
            for (y in 0 until h) for (x in 0 until w) {
                val pixel = image.getRGB(x, y)
                val distance = kotlin.math.hypot((x + .5) / w - .5, (y + .5) / h - .5)
                if (distance < .46 && pixel ushr 24 != 255) fail("$id leaks at $x,$y")
                if (distance > .65 && pixel ushr 24 != 0) fail("$id has a backing at $x,$y")
                if (pixel == 0xffffffff.toInt()) white++
            }
            assertTrue(white > w * h / 20, "$id must retain its white lettering")
        }
    }
}
