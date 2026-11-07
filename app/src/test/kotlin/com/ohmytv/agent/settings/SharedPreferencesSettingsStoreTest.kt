package com.ohmytv.agent.settings

import android.content.SharedPreferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedPreferencesSettingsStoreTest {

    @Test
    fun `写入读取与删除字符串`() {
        val store = SharedPreferencesSettingsStore(FakeSharedPreferences())

        store.update(put = mapOf("base_url" to "https://api.example.com"), remove = emptySet())

        assertEquals("https://api.example.com", store.getString("base_url"))

        store.update(put = emptyMap(), remove = setOf("base_url"))

        assertNull(store.getString("base_url"))
    }

    @Test
    fun `清空存储`() {
        val prefs = FakeSharedPreferences()
        val store = SharedPreferencesSettingsStore(prefs)
        store.update(put = mapOf("a" to "1", "b" to "2"), remove = emptySet())

        store.clear()

        assertTrue(prefs.values.isEmpty())
    }

    private class FakeSharedPreferences : SharedPreferences {
        val values = mutableMapOf<String, String?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()

        override fun getString(key: String, defValue: String?): String? =
            values[key] ?: defValue

        // 该假实现只保存字符串，其余类型直接返回默认值。
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            defValues

        override fun getInt(key: String, defValue: Int): Int = defValue

        override fun getLong(key: String, defValue: Long): Long = defValue

        override fun getFloat(key: String, defValue: Float): Float = defValue

        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue

        override fun contains(key: String): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = FakeEditor(values)

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
    }

    private class FakeEditor(
        private val values: MutableMap<String, String?>,
    ) : SharedPreferences.Editor {
        private val puts = mutableMapOf<String, String?>()
        private val removes = mutableSetOf<String>()
        private var clearAll = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor {
            puts[key] = value
            return this
        }

        override fun putStringSet(
            key: String,
            values: MutableSet<String>?,
        ): SharedPreferences.Editor = this

        override fun putInt(key: String, value: Int): SharedPreferences.Editor = this

        override fun putLong(key: String, value: Long): SharedPreferences.Editor = this

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor = this

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = this

        override fun remove(key: String): SharedPreferences.Editor {
            removes += key
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            clearAll = true
            return this
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            if (clearAll) {
                values.clear()
            }
            removes.forEach { values.remove(it) }
            puts.forEach { (key, value) -> values[key] = value }
        }
    }
}
