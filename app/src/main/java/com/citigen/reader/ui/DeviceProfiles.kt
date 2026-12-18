package com.citigen.reader.ui

import android.os.Build
import java.util.Locale
import kotlin.math.roundToInt

enum class DeviceKind { PHONE, FOLDABLE, TABLET }

/** One resolved display profile for the device CITIGEN is running on. */
data class DeviceProfile(
    val brand: String,
    val family: String,
    val kind: DeviceKind,
    val screenInches: Float,
    /** Canonical shorter-side width in dp, measured from the device class. */
    val shortSideDp: Int,
)

/**
 * Offline device-class catalogue covering Honor, Samsung, Huawei, OnePlus, Oppo,
 * Lenovo, Motorola, Xiaomi, Google, and Sony phones, foldables, and tablets.
 */
object DeviceProfiles {
    private data class Entry(
        val brand: String,
        val family: String,
        val kind: DeviceKind,
        val inches: Float,
        val shortSideDp: Int,
        val modelPrefixes: List<String> = emptyList(),
        val codenames: List<String> = emptyList(),
    )

    private val entries: List<Entry> = listOf(
        // Honor tablets, foldables & phones (MagicOS — including Honor 200 Pro / 200 / 200 Lite)
        Entry("HONOR", "Honor MagicPad 2", DeviceKind.TABLET, 12.3f, 840, listOf("ELN-W", "ELN2-")),
        Entry("HONOR", "Honor Pad 9 / 8", DeviceKind.TABLET, 11.5f, 800, listOf("HEY-W", "HEY2-", "BTK-W")),
        Entry("HONOR", "Honor Pad X9 / X8", DeviceKind.TABLET, 11.5f, 800, listOf("ELN-L", "AGM3-")),
        Entry("HONOR", "Honor Magic V3 / V2 / V", DeviceKind.FOLDABLE, 7.9f, 673, listOf("FCP-N", "VER-AN", "VER-N", "FRI-AN")),
        Entry("HONOR", "Honor 200 Pro", DeviceKind.PHONE, 6.78f, 393, listOf("ELP-AN", "ELP-NX")),
        Entry("HONOR", "Honor 200 / 200 Lite", DeviceKind.PHONE, 6.7f, 393, listOf("ELI-AN", "ELI-NX", "LLY-NX", "LLY-LX")),
        Entry("HONOR", "Honor Magic 6 / 5 Pro", DeviceKind.PHONE, 6.8f, 393, listOf("BVL-AN", "BVL-N", "PGT-AN", "PGT-N")),
        Entry("HONOR", "Honor 90 / 70", DeviceKind.PHONE, 6.7f, 393, listOf("REA-NX", "REA-AN", "FNE-NX")),

        // Samsung tablets, foldables & phones (One UI)
        Entry("SAMSUNG", "Galaxy Tab S10 / S9 Ultra", DeviceKind.TABLET, 14.6f, 900, listOf("SM-X920", "SM-X926", "SM-X910", "SM-X916")),
        Entry("SAMSUNG", "Galaxy Tab S10+ / S9+ / S8+", DeviceKind.TABLET, 12.4f, 800, listOf("SM-X820", "SM-X826", "SM-X810", "SM-X816", "SM-T970", "SM-T976")),
        Entry("SAMSUNG", "Galaxy Tab S9 / S8 / S7", DeviceKind.TABLET, 11.0f, 800, listOf("SM-X710", "SM-X716", "SM-T870", "SM-T875", "SM-T860", "SM-T865")),
        Entry("SAMSUNG", "Galaxy Tab S9 FE / S9 FE+", DeviceKind.TABLET, 10.9f, 800, listOf("SM-X510", "SM-X516", "SM-X610", "SM-X616")),
        Entry("SAMSUNG", "Galaxy Tab A9+", DeviceKind.TABLET, 11.0f, 800, listOf("SM-X210", "SM-X216", "SM-X218")),
        Entry("SAMSUNG", "Galaxy Tab A9", DeviceKind.TABLET, 8.7f, 600, listOf("SM-X110", "SM-X115", "SM-X117")),
        Entry("SAMSUNG", "Galaxy Tab A8", DeviceKind.TABLET, 10.5f, 800, listOf("SM-X200", "SM-X205")),
        Entry("SAMSUNG", "Galaxy Tab S6 Lite", DeviceKind.TABLET, 10.4f, 800, listOf("SM-P610", "SM-P613", "SM-P615", "SM-P620")),
        Entry("SAMSUNG", "Galaxy Z Fold", DeviceKind.FOLDABLE, 7.6f, 673, listOf("SM-F956", "SM-F946", "SM-F936", "SM-F926", "SM-F907")),
        Entry("SAMSUNG", "Galaxy Z Flip", DeviceKind.FOLDABLE, 6.7f, 360, listOf("SM-F741", "SM-F731", "SM-F721", "SM-F711")),
        Entry("SAMSUNG", "Galaxy S24 / S23 Ultra", DeviceKind.PHONE, 6.8f, 384, listOf("SM-S928", "SM-S918")),
        Entry("SAMSUNG", "Galaxy S24 / S23 / S22", DeviceKind.PHONE, 6.1f, 360, listOf("SM-S921", "SM-S926", "SM-S911", "SM-S916", "SM-S901")),
        Entry("SAMSUNG", "Galaxy Note / S20", DeviceKind.PHONE, 6.7f, 360, listOf("SM-N", "SM-G98", "SM-G99")),
        Entry("SAMSUNG", "Galaxy A55 / A54 / A34", DeviceKind.PHONE, 6.4f, 385, listOf("SM-A556", "SM-A546", "SM-A356", "SM-A346")),
        Entry("SAMSUNG", "Galaxy A15 / A14 / A13", DeviceKind.PHONE, 6.6f, 360, listOf("SM-A155", "SM-A156", "SM-A145", "SM-A135", "SM-A125")),

        // Huawei tablets, foldables & phones (HarmonyOS / EMUI)
        Entry("HUAWEI", "MatePad Pro 13.2", DeviceKind.TABLET, 13.2f, 840, listOf("PCE-W", "PCE-AL")),
        Entry("HUAWEI", "MatePad Pro 11", DeviceKind.TABLET, 11.0f, 800, listOf("GOT-W", "GOT-AL", "XYAO-W")),
        Entry("HUAWEI", "MatePad 11.5 / 11.5 S", DeviceKind.TABLET, 11.5f, 800, listOf("BTK-W", "BTK-AL", "TGR-W")),
        Entry("HUAWEI", "MatePad 11", DeviceKind.TABLET, 10.95f, 800, listOf("DBY-W", "DBY-L", "DBY2-")),
        Entry("HUAWEI", "MatePad SE / 10.4", DeviceKind.TABLET, 10.4f, 800, listOf("AGS5-", "AGS3-", "AGS6-", "BAH3-", "BAH4-", "BAH2-")),
        Entry("HUAWEI", "Mate X", DeviceKind.FOLDABLE, 7.8f, 673, listOf("ALT-AL", "TET-AN")),
        Entry("HUAWEI", "Pura 70 / P60", DeviceKind.PHONE, 6.6f, 393, listOf("ADY-AL", "HBN-AL", "HBN-LX", "MNA-AL", "MNA-LX")),
        Entry("HUAWEI", "Mate 60", DeviceKind.PHONE, 6.7f, 393, listOf("ALN-AL", "ALN-LX", "BRA-AL")),
        Entry("HUAWEI", "Nova", DeviceKind.PHONE, 6.6f, 393, listOf("BLK-AL", "FOA-AL", "FIN-AL", "CTR-LX")),

        // OnePlus & Oppo (OxygenOS / ColorOS)
        Entry("ONEPLUS", "OnePlus Pad / Pad 2", DeviceKind.TABLET, 11.6f, 800, listOf("OPD2203", "OPD2403", "OPD2404")),
        Entry("ONEPLUS", "OnePlus 12 / 12R / 11", DeviceKind.PHONE, 6.7f, 412, listOf("CPH2581", "CPH2609", "CPH2449", "PJD110", "PHB110")),
        Entry("ONEPLUS", "OnePlus Nord", DeviceKind.PHONE, 6.7f, 412, listOf("CPH24", "CPH25", "CPH26")),
        Entry("OPPO", "Oppo Pad 2 / Pad Air", DeviceKind.TABLET, 11.6f, 800, listOf("OPD2201", "OPD2202", "X21N2")),
        Entry("OPPO", "Oppo Find X7 / X6", DeviceKind.PHONE, 6.8f, 412, listOf("PHZ110", "PHY110", "PGFM10", "CPH2551")),
        Entry("OPPO", "Oppo Reno 12 / 11 / 10", DeviceKind.PHONE, 6.7f, 393, listOf("CPH2625", "CPH2629", "CPH2599", "CPH2531")),

        // Lenovo tablets & phones (ZUI)
        Entry("LENOVO", "Lenovo Tab P12 / P12 Pro", DeviceKind.TABLET, 12.7f, 900, listOf("TB370", "TB371", "TB-Q706")),
        Entry("LENOVO", "Lenovo Tab P11 / P11 Pro", DeviceKind.TABLET, 11.0f, 800, listOf("TB350", "TB351", "TB-J606", "TB-J616", "TB-J706")),
        Entry("LENOVO", "Lenovo Tab M11 / M10", DeviceKind.TABLET, 11.0f, 800, listOf("TB330", "TB328", "TB-X606")),
        Entry("LENOVO", "Lenovo Yoga Tab / Legion Tab", DeviceKind.TABLET, 13.0f, 800, listOf("YT-K606", "YT-X705", "TB320")),

        // Motorola phones, foldables & tablets
        Entry("MOTOROLA", "Moto Edge 50 / 40", DeviceKind.PHONE, 6.6f, 412, listOf("XT2403", "XT2405", "XT2427", "XT2303")),
        Entry("MOTOROLA", "Moto G", DeviceKind.PHONE, 6.6f, 393, listOf("XT2417", "XT2419", "XT2335")),
        Entry("MOTOROLA", "Razr", DeviceKind.FOLDABLE, 6.7f, 360, listOf("XT2321", "XT2451", "XT2453")),
        Entry("MOTOROLA", "Moto Tab", DeviceKind.TABLET, 11.0f, 800, listOf("XT2175", "XT2261")),

        // Xiaomi / Redmi / POCO tablets & phones (HyperOS / MIUI)
        Entry("XIAOMI", "Xiaomi Pad 6", DeviceKind.TABLET, 11.0f, 800, listOf("23043RP34"), listOf("PIPA")),
        Entry("XIAOMI", "Xiaomi Pad 6 Pro", DeviceKind.TABLET, 11.0f, 800, listOf("23046RP50"), listOf("LIUQIN")),
        Entry("XIAOMI", "Xiaomi Pad 6 Max", DeviceKind.TABLET, 14.0f, 840, listOf("23078RKD5"), listOf("SHENG")),
        Entry("XIAOMI", "Xiaomi Pad 5", DeviceKind.TABLET, 11.0f, 800, listOf("21051182"), listOf("NABU")),
        Entry("XIAOMI", "Xiaomi Pad 5 Pro", DeviceKind.TABLET, 12.4f, 800, listOf("22081281"), listOf("ELISH", "ENUMA", "DAGU")),
        Entry("XIAOMI", "Redmi Pad", DeviceKind.TABLET, 10.6f, 800, listOf("22081283"), listOf("YUNLUO")),
        Entry("XIAOMI", "Redmi Pad SE", DeviceKind.TABLET, 11.0f, 800, listOf("23073RPB"), listOf("TAPAS")),
        Entry("XIAOMI", "Redmi Pad Pro", DeviceKind.TABLET, 12.1f, 800, listOf("2405CPD"), listOf("RUANSHI")),
        Entry("XIAOMI", "Xiaomi 14 Ultra", DeviceKind.PHONE, 6.7f, 393, listOf("2405CPX")),
        Entry("XIAOMI", "Xiaomi 14", DeviceKind.PHONE, 6.4f, 393, listOf("23127PN0", "2311DRK48")),
        Entry("XIAOMI", "Xiaomi 13", DeviceKind.PHONE, 6.4f, 393, listOf("2211133", "2210132")),
        Entry("XIAOMI", "Xiaomi 12", DeviceKind.PHONE, 6.3f, 393, listOf("2201123", "2201122")),
        Entry("XIAOMI", "Redmi Note 13", DeviceKind.PHONE, 6.7f, 393, listOf("2312DRA", "23124RA7", "2312DRAABC")),
        Entry("XIAOMI", "Redmi Note 12", DeviceKind.PHONE, 6.7f, 393, listOf("22111317", "23021RAA2")),
        Entry("XIAOMI", "Redmi 13C", DeviceKind.PHONE, 6.7f, 360, listOf("23108RN04", "23100RN82")),
        Entry("XIAOMI", "POCO X6", DeviceKind.PHONE, 6.7f, 393, listOf("23122PCD")),
        Entry("XIAOMI", "POCO F6", DeviceKind.PHONE, 6.7f, 393, listOf("24069PC21")),

        // Google / Nothing / Asus / Sony
        Entry("GOOGLE", "Pixel Tablet", DeviceKind.TABLET, 11.0f, 800, listOf("PIXELTABLET"), listOf("TANGORPRO")),
        Entry("GOOGLE", "Pixel Fold", DeviceKind.FOLDABLE, 7.6f, 673, listOf("PIXELFOLD"), listOf("FELIX")),
        Entry("GOOGLE", "Pixel 9 / 8 / 7 / 6", DeviceKind.PHONE, 6.3f, 412, listOf("PIXEL9", "PIXEL8", "PIXEL7", "PIXEL6"), listOf("TOKAY", "CAIMAN", "KOMODO", "SHIBA", "HUSKY", "PANTHER", "CHEETAH", "RAVEN", "ORIOLE")),
        Entry("NOTHING", "Nothing Phone", DeviceKind.PHONE, 6.7f, 412, listOf("A063", "A065", "A142")),
        Entry("ASUS", "ROG Phone / Zenfone", DeviceKind.PHONE, 6.7f, 393, listOf("ASUS_AI22", "ASUS_AI23", "ASUS_AI24")),
        Entry("SONY", "Xperia", DeviceKind.PHONE, 6.5f, 411, listOf("XQ-")),
    )

    fun resolve(
        manufacturer: String = Build.MANUFACTURER,
        model: String = Build.MODEL,
        device: String = Build.DEVICE,
        product: String = Build.PRODUCT,
        smallestWidthDp: Int = 0,
    ): DeviceProfile? {
        val brand = normalize(manufacturer)
        val modelKey = normalize(model)
        val deviceKey = normalize(device)
        val productKey = normalize(product)

        entries.firstOrNull { entry ->
            entry.brand.isNotEmpty() && brand.contains(entry.brand) &&
                (
                    entry.modelPrefixes.any { modelKey.startsWith(normalize(it)) } ||
                        entry.codenames.any {
                            deviceKey.startsWith(normalize(it)) || productKey.contains(normalize(it))
                        }
                    )
        }?.let { entry ->
            return DeviceProfile(entry.brand, entry.family, entry.kind, entry.inches, entry.shortSideDp)
        }

        return brandFallback(brand, modelKey, deviceKey, productKey, smallestWidthDp)
    }

    private fun brandFallback(
        brand: String,
        model: String,
        device: String,
        product: String,
        smallestWidthDp: Int,
    ): DeviceProfile? {
        val tabletByWindow = smallestWidthDp >= 600
        val looksLikeTablet = tabletByWindow ||
            model.contains("PAD") || model.contains("TAB") ||
            device.contains("PAD") || product.contains("PAD") ||
            device.contains("TAB") || product.contains("TAB")

        fun tablet(brandName: String, family: String, shortSideDp: Int = 800) =
            DeviceProfile(brandName, family, DeviceKind.TABLET, 0f, shortSideDp)

        fun phone(brandName: String, family: String, shortSideDp: Int) =
            DeviceProfile(brandName, family, DeviceKind.PHONE, 0f, shortSideDp)

        return when {
            brand.contains("SAMSUNG") -> when {
                model.startsWith("SM-T") || model.startsWith("SM-X") || model.startsWith("SM-P") ->
                    tablet("SAMSUNG", "Samsung Galaxy Tab")
                model.startsWith("SM-F") -> DeviceProfile("SAMSUNG", "Samsung Galaxy Fold", DeviceKind.FOLDABLE, 0f, 673)
                else -> phone("SAMSUNG", "Samsung Galaxy", 360)
            }
            brand.contains("XIAOMI") || brand.contains("REDMI") || brand.contains("POCO") ->
                if (looksLikeTablet) tablet("XIAOMI", "Xiaomi / Redmi Pad")
                else phone("XIAOMI", "Xiaomi / Redmi / POCO", 393)
            brand.contains("HUAWEI") ->
                if (looksLikeTablet || model.startsWith("AGS") || model.startsWith("BAH") ||
                    model.startsWith("DBY") || model.startsWith("KOB") || model.startsWith("MRX") ||
                    model.startsWith("SCM") || model.startsWith("CMR") || model.startsWith("JDN") ||
                    model.startsWith("BTV") || model.startsWith("BZA")
                ) {
                    tablet("HUAWEI", "Huawei MatePad")
                } else {
                    phone("HUAWEI", "Huawei", 393)
                }
            brand.contains("HONOR") ->
                if (looksLikeTablet) tablet("HONOR", "Honor Pad")
                else phone("HONOR", "Honor", 393)
            brand.contains("ONEPLUS") || brand.contains("OPPO") || brand.contains("REALME") ||
                brand.contains("VIVO") || brand.contains("IQOO") ->
                if (looksLikeTablet) tablet(brand, "$brand Pad") else phone(brand, brand, 412)
            brand.contains("LENOVO") ->
                if (looksLikeTablet || model.startsWith("TB") || model.startsWith("YT")) {
                    tablet("LENOVO", "Lenovo Tab")
                } else {
                    phone("LENOVO", "Lenovo", 412)
                }
            brand.contains("GOOGLE") ->
                if (looksLikeTablet) tablet("GOOGLE", "Pixel Tablet") else phone("GOOGLE", "Pixel", 412)
            brand.contains("MOTOROLA") ->
                if (looksLikeTablet) tablet("MOTOROLA", "Moto Tab") else phone("MOTOROLA", "Moto", 412)
            brand.contains("TCL") ->
                if (looksLikeTablet || model.contains("NXTPAPER")) {
                    tablet("TCL", "TCL Nxtpaper")
                } else {
                    phone("TCL", "TCL", 412)
                }
            brand.contains("ASUS") ->
                if (looksLikeTablet) tablet("ASUS", "Asus Tablet") else phone("ASUS", "Asus", 393)
            brand.contains("NOKIA") ->
                if (looksLikeTablet) tablet("NOKIA", "Nokia Tab") else phone("NOKIA", "Nokia", 412)
            brand.contains("SONY") -> phone("SONY", "Sony Xperia", 411)
            brand.contains("NOTHING") -> phone("NOTHING", "Nothing Phone", 412)
            brand.contains("TECNO") || brand.contains("INFINIX") || brand.contains("ITEL") ->
                if (looksLikeTablet) tablet(brand, "$brand Pad") else phone(brand, brand, 392)
            brand.contains("ZTE") || brand.contains("NUBIA") || brand.contains("REDMAGIC") ->
                if (looksLikeTablet) tablet(brand, "$brand Pad") else phone(brand, brand, 412)
            looksLikeTablet -> tablet(brand.ifBlank { "Android" }, "Android tablet")
            else -> null
        }
    }

    /** Human-readable label used by Settings > Diagnostics. */
    fun describe(profile: DeviceProfile?): String {
        val base = profile?.family
            ?: "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "This device" }
        val kind = when (profile?.kind) {
            DeviceKind.TABLET -> "tablet"
            DeviceKind.FOLDABLE -> "foldable"
            else -> "phone"
        }
        val inches = profile?.screenInches?.takeIf { it > 0f }?.let { " · ${it.roundToInt()}\u0022" }.orEmpty()
        return "$base · $kind$inches"
    }

    private fun normalize(value: String): String =
        value.uppercase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "")
}
