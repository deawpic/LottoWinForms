package com.lotto.domain.enums

/**
 * Lottery bet types matching lotto_v3.xlsm sheets and WinForms SQLite CHECK constraints.
 */
enum class BetType(
    val dbCode: String,
    val thaiLabel: String,
    val digitLength: Int,
    val numberSpaceSize: Int,
    val defaultRank: Int,
) {
    TwoUp("TWO_UP", "2 ตัวบน", 2, 100, 45),
    TwoDown("TWO_DOWN", "2 ตัวล่าง", 2, 100, 69),
    ThreeUp("THREE_UP", "3 ตัวบน", 3, 1000, 699),
    ThreeDown("THREE_DOWN", "3 ตัวล่าง", 3, 1000, 780),
    RunTwo("RUN_TWO", "วิ่ง 2 ตัว", 1, 10, 9),
    RunThree("RUN_THREE", "วิ่ง 3 ตัว", 1, 10, 8),
    ThreeToad("THREE_TOAD", "3 ตัวโต๊ด", 3, 1000, 0),
    ThreeToadAdj("THREE_TOAD_ADJ", "แปลงโต๊ด (ปรับยอด)", 3, 1000, 0);

    companion object {
        val cutEligibleTypes: List<BetType> = listOf(
            TwoUp,
            TwoDown,
            ThreeUp,
            ThreeDown,
            RunTwo,
            RunThree,
        )

        fun parseDbCode(code: String): BetType =
            entries.firstOrNull { it.dbCode == code }
                ?: throw IllegalArgumentException("Unknown bet_type code: '$code'")
    }
}

enum class RiskFormula(val value: Int, val thaiLabel: String) {
    Formula1(1, "สูตร 1"),
    Formula2(2, "สูตร 2"),
    Formula3(3, "สูตร 3");

    companion object {
        fun fromInt(value: Int): RiskFormula =
            entries.firstOrNull { it.value == value } ?: Formula1
    }
}

enum class EntryMode(val dbCode: String) {
    TwoDirect("TWO_DIRECT"),
    ThreeDirectToad("THREE_DIRECT_TOAD"),
    ThreePerm("THREE_PERM"),
    Run("RUN"),
    Door19("DOOR_19"),
    ImportXlsm("IMPORT_XLSM");

    companion object {
        fun parseDbCode(code: String): EntryMode =
            entries.firstOrNull { it.dbCode == code } ?: TwoDirect
    }
}

enum class PeriodStatus(val dbCode: String, val thaiLabel: String) {
    Open("OPEN", "เปิดรับ"),
    Settled("SETTLED", "ออกผลแล้ว"),
    Archived("ARCHIVED", "เก็บถาวร");

    companion object {
        fun parseDbCode(code: String): PeriodStatus =
            entries.firstOrNull { it.dbCode == code } ?: Open
    }
}
