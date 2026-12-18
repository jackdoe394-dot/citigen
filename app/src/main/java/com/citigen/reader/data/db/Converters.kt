package com.citigen.reader.data.db

import androidx.room.TypeConverter
import com.citigen.reader.data.model.BookFormat

class Converters {
    @TypeConverter
    fun bookFormatToString(value: BookFormat): String = value.name

    @TypeConverter
    fun stringToBookFormat(value: String): BookFormat =
        BookFormat.entries.firstOrNull { it.name == value } ?: BookFormat.UNKNOWN
}
