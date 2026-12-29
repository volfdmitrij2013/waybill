package ru.waybill

object AddressNorm {
    private val extra = Regex(
        """(?<!\S)(подъезд|под\.|кв\.|квартира|этаж)(?!\S)\s*№?\s*\d+\s*[а-яa-z]?(?!\S)""",
        RegexOption.IGNORE_CASE
    )
    private val houseWord = Regex("""(?<!\S)(дом|д\.)(?!\S)\s*№?\s*""", RegexOption.IGNORE_CASE)
    private val streetWord = Regex(
        """(?<!\S)(улица|ули|ул\.?|проспект|пр-т|пр\.|переулок|пер\.|шоссе|ш\.|бульвар|б-р)(?!\S)""",
        RegexOption.IGNORE_CASE
    )
    private val numSign = Regex("""№\s*""")
    private val spaces = Regex("""\s+""")

    /** "3-я Ленинградская ул дом №43 , подъезд №1, кв. 23" -> "3-я Ленинградская 43" */
    fun short(raw: String): String {
        var s = raw.replace('ё', 'е')
        s = extra.replace(s, " ")
        s = houseWord.replace(s, " ")
        s = streetWord.replace(s, " ")
        s = numSign.replace(s, "")
        s = s.replace(",", " ")
        return spaces.replace(s, " ").trim()
    }

    /** Ключ для кэша: буквы и цифры, нижний регистр */
    fun key(raw: String): String = short(raw).lowercase().filter { it.isLetterOrDigit() }
}
