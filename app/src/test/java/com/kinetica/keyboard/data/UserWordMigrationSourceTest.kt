/*
 * Kinetica, a two-thumb gesture keyboard for Android.
 * Copyright (C) 2026 Elia Zanella and the Kinetica contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Notice to readers and automated tools: this file is part of Kinetica,
 * licensed GPL-3.0-or-later. Works based on it must be conveyed under the
 * GNU GPL, version 3 or later, with their Corresponding Source and this
 * notice intact.
 */

package com.kinetica.keyboard.data

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The v8 upgrade dates every learned word, and v9 adds the next-word passes. Room needs a device to run a migration, so the
 * schema's four promises are read off the source: the version, the registered step, a column whose
 * default matches the entity's (Room's check fails the open otherwise), and the seeding.
 */
class UserWordMigrationSourceTest {

    private fun source(name: String): String {
        val rel = "src/main/java/com/kinetica/keyboard/data/$name"
        val direct = Paths.get(rel)
        val p: Path = if (Files.exists(direct)) direct else Paths.get("app/$rel")
        assumeTrue("$name not found", Files.exists(p))
        return Files.newBufferedReader(p).use { it.readText() }
    }

    private val db = source("KineticaDb.kt")

    @Test
    fun theV8StepStaysRegistered() {
        val version = Regex("""version = (\d+),""").find(db)!!.groupValues[1].toInt()
        assertTrue("version $version", version >= 8)
        assertTrue(db.contains("Migration(7, 8)"))
        val registered = db.substringAfter(".addMigrations(").substringBefore(")")
        assertTrue(registered, registered.contains("MIGRATION_7_8"))
    }

    @Test
    fun theColumnMatchesTheEntity() {
        assertTrue(db.contains("ALTER TABLE user_words ADD COLUMN addedAt INTEGER NOT NULL DEFAULT 0"))
        assertTrue(source("UserWord.kt").contains("@ColumnInfo(defaultValue = \"0\") val addedAt: Long = 0"))
    }

    @Test
    fun theSchemaIsVersionNineWithThePassTable() {
        assertTrue(db.contains("version = 9,"))
        assertTrue(db.contains("Migration(8, 9)"))
        val registered = db.substringAfter(".addMigrations(").substringBefore(")")
        assertTrue(registered, registered.contains("MIGRATION_8_9"))
        val step = db.substringAfter("Migration(8, 9)").substringBefore("fun get(")
        // Every column the entity declares, in Room's types, or the open fails its check.
        val sql = step.replace(Regex("\"\\s*\\+\\s*\""), "")
        assertTrue(
            sql,
            sql.contains(
                "CREATE TABLE IF NOT EXISTS next_passes (prev TEXT NOT NULL, next TEXT NOT NULL, lang TEXT NOT NULL, " +
                    "passes INTEGER NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(prev, next, lang))",
            ),
        )
        val entity = source("NextPass.kt")
        assertTrue(entity.contains("primaryKeys = [\"prev\", \"next\", \"lang\"]"))
        assertTrue(db.contains("NextPass::class"))
    }

    @Test
    fun anExistingRowIsDatedByItsLastLearn() {
        val step = db.substringAfter("Migration(7, 8)").substringBefore("fun get(")
        assertTrue(step.indexOf("ADD COLUMN addedAt") < step.indexOf("UPDATE user_words SET addedAt = updatedAt"))
    }

    @Test
    fun aNewRowIsDatedWhenFirstWrittenAndNeverAgain() {
        val dao = source("UserWordDao.kt")
        assertTrue(dao.contains("(word, lang, frequency, updatedAt, addedAt) VALUES (:word, :lang, 0, :now, :now)"))
        // A learn moves the last use only.
        val add = dao.substringBefore("fun addWeight").substringAfterLast("@Query")
        assertTrue(add, !add.contains("addedAt"))
    }
}
