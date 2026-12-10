package fi.metropolia.facilitymanagement.data

/** Static demo data, used by [fi.metropolia.facilitymanagement.data.repository.MockRepository]. */
object MockData {

    /** Shifts relative to the week's Monday (dayOffset 0 = Monday). */
    private data class ShiftTemplate(
        val id: String, val dayOffset: Int, val title: String, val employee: String,
        val type: ShiftType, val time: String, val location: String, val notes: String,
    )

    // Sunday (offset 6) intentionally empty → tests the "No shifts" state.
    private val shiftTemplates = listOf(
        // Monday
        ShiftTemplate("s4", 0, "Sanitization", "Sarah T.", ShiftType.Normal, "07:00 – 15:00", "Lobby & Entrance", "Morning entrance and lobby sanitization."),
        ShiftTemplate("s11", 0, "Waste Removal", "Aino Virtanen", ShiftType.Normal, "15:00 – 19:00", "Loading Dock", "Collect and sort general waste."),
        // Tuesday
        ShiftTemplate("s5", 1, "Terminal Bio", "Marcus Vance", ShiftType.Hazardous, "15:00 – 23:00", "Isolation Unit 1C", "Full PPE required."),
        ShiftTemplate("s12", 1, "Floor Care", "Juho Lehtonen", ShiftType.Training, "08:00 – 12:00", "Main Corridor", "Scrubber machine training."),
        // Wednesday
        ShiftTemplate("s6", 2, "Deep Disinfection", "David Kim", ShiftType.Normal, "08:00 – 16:00", "Operating Room 4", "Post-surgery deep disinfection."),
        ShiftTemplate("s13", 2, "Window Cleaning", "Aino Virtanen", ShiftType.Normal, "10:00 – 14:00", "Cafeteria", "Interior glass and frames."),
        // Thursday (matches the mockup)
        ShiftTemplate("s1", 3, "Sanitization", "Marcus Vance", ShiftType.Normal, "07:00 – 15:00", "Surgery Wing 3B", "Standard surface sanitization of corridors and waiting areas."),
        ShiftTemplate("s2", 3, "Deep Disinfection", "Sarah T.", ShiftType.Training, "09:00 – 13:00", "Patient Ward 2A", "Supervised training shift. Follow deep-disinfection checklist."),
        ShiftTemplate("s3", 3, "Terminal Bio", "David Kim", ShiftType.Hazardous, "14:00 – 22:00", "Isolation Unit 1C", "Full PPE required. Bio-hazard waste protocol applies."),
        // Friday
        ShiftTemplate("s7", 4, "Sanitization", "David Kim", ShiftType.Normal, "07:00 – 15:00", "Surgery Wing 3B", "Standard surface sanitization."),
        ShiftTemplate("s8", 4, "Deep Disinfection", "Sarah T.", ShiftType.Training, "10:00 – 14:00", "Patient Ward 2A", "Second training shift."),
        // Saturday
        ShiftTemplate("s9", 5, "Sanitization", "Marcus Vance", ShiftType.Normal, "09:00 – 15:00", "Cafeteria", "Weekend reduced coverage."),
    )

    /** Builds the demo shifts for the week that starts on [mondayIso]. */
    fun shiftsForWeek(mondayIso: String): List<Shift> {
        val p = mondayIso.split("-").map { it.toInt() }
        val monday = Dates.toEpochDay(SimpleDate(p[0], p[1], p[2]))
        return shiftTemplates.map {
            Shift(it.id, Dates.fromEpochDay(monday + it.dayOffset).iso, it.title, it.employee, it.type, it.time, it.location, it.notes)
        }
    }

    // Covers every stock state: In Stock, Low Stock (< 10), Out of Stock (0).
    val products = listOf(
        Product("PRD-7702", "6430012345679", "ViroGuard Broad-Spectrum Disinfectant", "Hospital-Grade Disinfectant & Virucide Spray | 1L RTU", 18, "Ready-to-use virucidal spray. Contact time 60 s. Store below 25 °C."),
        Product("PRD-7703", "6430012345686", "ViroGuard Broad-Spectrum Surface Disinfectant", "Hospital-Grade Disinfectant Solution | 1L RTU Trigger Spray", 18, "Surface disinfectant for non-porous surfaces. Contact time 2 min."),
        Product("PRD-3190", "6430098765439", "OxyBright Enzyme Deep Cleaner", "Heavy-Duty Multi-Surface Floor Concentrate (5 Gal)", 6, "Dilute 1:64 for daily use, 1:32 for heavy soil."),
        Product("PRD-1105", "6430011112227", "NitriSafe Nitrile Gloves (M)", "Powder-Free Examination Gloves | Box of 100", 120, "EN 455 certified. Single use."),
        Product("PRD-2240", "6430033334447", "CrystalView Glass Cleaner", "Streak-Free Glass & Mirror Cleaner | 750ml", 45, "Spray and wipe with microfiber cloth."),
        Product("PRD-4410", "6430055556667", "FlexiMop Microfiber Mop Head", "Reusable Flat Mop Pad | 40cm", 0, "Machine washable up to 95 °C. Restock pending."),
        Product("PRD-5021", "6430077778887", "HeavyDuty Waste Bags 125L", "Black Polyethylene Bin Liners | Roll of 25", 9, "Tear-resistant, 40 µm."),
        Product("PRD-6300", "6430099990007", "PureHands Alcohol Sanitizer", "70% Ethanol Hand Rub Gel | 500ml Pump", 40, "Dermatologically tested."),
    )

    /** Standard checklist every demo area gets. */
    val checklist = listOf(
        "Empty bins and replace liners", "Wipe and disinfect touch surfaces", "Vacuum or mop floors",
        "Restock paper, soap and sanitizer", "Store chemicals safely and lock the cupboard",
    )

    /** Tests can pin "today" for the demo checklist (null = the mock clock). */
    var today: String? = null

    /** Staff for shift planning in demo mode. */
    val people = listOf(
        UserSummary("u1", "Aino Virtanen", role = "Worker"),
        UserSummary("u2", "David Kim", role = "Worker"),
        UserSummary("u3", "Juho Lehtonen", role = "Supervisor"),
        UserSummary("u4", "Marcus Vance", role = "Worker"),
    )

    val areaStats = AreaStats(activeZones = 14, chemicals = 32, keysOut = 28)

    // Includes a missing key ring (1 / 2 Present) and an area without key rings.
    val areas = listOf(
        Area(
            id = "a1",
            name = "Surgery Wing 3B - Sterile Corridor",
            zone = "Zone 3B-S",
            category = "High Sanitation / Bio-Grade",
            lastCleaned = "Cleaned 25m ago",
            chemicals = listOf("Virucidal RTU (500ml)", "Microfiber Spun-lace", "Bio-Neutralizer Foam"),
            keyRings = listOf(
                KeyRing("k1", "Key Ring #04", "Tag: #NF-8821 • Slot A2", KeyKind.NfcRing, nfcTag = "NF-8821"),
                KeyRing("k2", "Emergency Egress Master #01", "Vault Slot A3 • Armed", KeyKind.VaultMaster),
            ),
        ),
        Area(
            id = "a2",
            name = "Patient Ward 2A - General",
            zone = "Zone 2A-G",
            category = "Standard Sanitation",
            lastCleaned = "Cleaned 2h ago",
            chemicals = listOf("Neutral Floor Cleaner", "Glass Cleaner"),
            keyRings = listOf(
                KeyRing("k3", "Key Ring #11", "Tag: #NF-1204 • Slot B1", KeyKind.NfcRing, nfcTag = "NF-1204"),
                KeyRing("k4", "Key Ring #12", "Tag: #NF-1205 • Slot B2", KeyKind.NfcRing, nfcTag = "NF-1205", present = false),
            ),
        ),
        Area(
            id = "a3",
            name = "Isolation Unit 1C - Negative Pressure",
            zone = "Zone 1C-H",
            category = "Hazardous / Bio-Level 2",
            lastCleaned = "Cleaned 5h ago",
            chemicals = listOf("Chlorine Tablets", "Bio-Neutralizer Foam", "Disposable Wipes"),
            keyRings = listOf(
                KeyRing("k5", "Key Ring #07", "Tag: #NF-3307 • Slot C1", KeyKind.NfcRing, nfcTag = "NF-3307"),
                KeyRing("k6", "Bio Vault Master #02", "Vault Slot C4 • Armed", KeyKind.VaultMaster),
            ),
        ),
        Area(
            id = "a4",
            name = "Main Cafeteria",
            zone = "Zone G-01",
            category = "General Cleaning",
            lastCleaned = "Cleaned 1d ago",
            chemicals = listOf("Degreaser", "Neutral Floor Cleaner"),
        ),
    )

    val keys = listOf(
        KeyItem("key1", "Key Ring #04", "#NF-8821", "Surgery Wing 3B", "Marcus Vance", checkedOutAt = "2026-01-01T06:00:00Z", overdue = true),
        KeyItem("key2", "Key Ring #11", "04A23B1C5D6E80", "Patient Ward 2A", null),
        KeyItem("key3", "Key Ring #12", "#NF-1205", "Patient Ward 2A", "Sarah T."),
        KeyItem("key4", "Key Ring #07", "#NF-3307", "Isolation Unit 1C", "David Kim"),
        KeyItem("key5", "Emergency Egress Master #01", "#NF-0001", "Vault A3", null),
        KeyItem("key6", "Bio Vault Master #02", "#NF-0002", "Vault C4", null),
    )
}
