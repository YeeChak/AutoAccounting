/*
 * Copyright (C) 2024 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package org.ezbook.server.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Transaction
import org.ezbook.server.db.model.SettingModel

@Dao
interface SettingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(setting: SettingModel)

    @Update
    suspend fun update(setting: SettingModel)

    @Query("SELECT * FROM SettingModel WHERE `key` = :key limit 1")
    suspend fun query(key: String): SettingModel?

    @Query("SELECT * FROM SettingModel")
    suspend fun load(): List<SettingModel>

    @Query("SELECT * FROM SettingModel WHERE `key` IN (:keys)")
    suspend fun loadKeys(keys: List<String>): List<SettingModel>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChanged(values: List<SettingModel>)

    @Transaction
    suspend fun applyChanges(values: Map<String, String>) {
        val changes = changedSettings(load(), values)
        if (changes.isNotEmpty()) insertChanged(changes)
    }


    suspend fun set(key: String, value: String) {
        val setting = query(key)
        if (setting == null) {
            insert(SettingModel().apply {
                this.key = key
                this.value = value
            })
        } else if (setting.value != value) {
            setting.value = value
            update(setting)
        }
    }

}

fun changedSettings(existing: List<SettingModel>, values: Map<String, String>): List<SettingModel> {
    val current = existing.associateBy { it.key }
    return values.mapNotNull { (name, text) ->
        val old = current[name]
        if (old?.value == text) null else SettingModel().apply {
            id = old?.id ?: 0
            key = name
            value = text
        }
    }
}
