package com.boyce.guangjian.grading

private val brandsById = (cameras + phones).associateBy { it.id }

private val brandNames = buildMap {
    for (brand in brandsById.values) {
        put(brand.id, brand)
        put(brand.name.lowercase(), brand)
        put(brand.zh.lowercase(), brand)
    }
    fun aliases(id: String, vararg names: String) {
        for (name in names) put(name, brandsById.getValue(id))
    }
    aliases("xiaomi", "redmi", "红米", "poco", "pocophone", "beijing xiaomi")
    aliases("apple", "iphone", "ipad", "苹果")
    aliases("olympus", "om system", "om digital solutions")
    aliases("fujifilm", "fuji")
    aliases("hasselblad", "victor hasselblad")
    aliases("dji", "sz dji", "shenzhen dji")
    aliases("insta360", "insta 360", "arashi vision")
    aliases("oppo", "guangdong oppo")
    aliases("oneplus", "one plus")
}

// Only accept a leading name. Lens and co-branding credits may follow the model.
private fun String.namedBrand(): Brand? = brandNames.entries.firstOrNull { (name, _) ->
    startsWith(name) && (length == name.length || !this[name.length].isLetter())
}?.value

private fun models(id: String, pattern: String) =
    Regex("""^(?:$pattern)(?=$|[\s_/-])""") to brandsById.getValue(id)

private val modelFamilies = listOf(
    models("canon", """eos|eos[rm]?\d+[a-z]*|powershot|ixus"""),
    models("sony", """(?:ilce|ilme|dsc|slt|dslr|nex|zv)-[a-z]*\d+[a-z0-9]*|xperia"""),
    models("nikon", """coolpix|z (?:[5-9]|30|50|fc|f)(?:ii|iii)?|d[3578]\d{2,3}[asx]?"""),
    models("fujifilm", """x-(?:[theas]|pro)\d+[a-z]*|x100(?:t|f|v|vi)|gfx ?\d+[a-z]*"""),
    models("panasonic", """(?:dc|dmc)-[a-z]+\d+[a-z0-9]*"""),
    models("olympus", """om-[135]|e-(?:m|pl?|pm)\d+(?:marki{2,3})?"""),
    models("ricoh", """gr ?(?:iiix?|ii|iv|[234]x?)|gr digital"""),
    models("hasselblad", """x[12]d(?:-50c)?|907x|h[456]d"""),
    models("dji", """fc\d{4}[a-z]?|osmo|mavic|zenmuse"""),
    models("samsung", """sm-[a-z]\d{3}[a-z0-9]*|galaxy"""),
    models("xiaomi", """mi ?(?:\d{1,2}[a-z]*|mix|note|max)|25010pn30[gc]"""),
    models("huawei", """mate ?\d+|pura ?\d+"""),
    models("oppo", """find [xn]\d+|reno\d+""")
)

// Short codes can overlap phone models (e.g. vivo X100s and iQOO Z9).
private val shortModels = listOf(
    models("nikon", """z(?:[5-9]|30|50|fc|f)(?:ii|iii)?|d(?:[1-6]|[45789]0)[sx]?"""),
    models("fujifilm", """x100s"""),
    models("leica", """q[23]|m1[01]""")
)

internal fun PhotoInfo.detectBrand(): Brand? {
    val model = camera.trim().lowercase()
    return model.namedBrand()
        ?: modelFamilies.firstOrNull { (pattern, _) -> pattern.containsMatchIn(model) }?.second
        ?: make.trim().lowercase().namedBrand()
        ?: shortModels.firstOrNull { (pattern, _) -> pattern.matches(model) }?.second
}
