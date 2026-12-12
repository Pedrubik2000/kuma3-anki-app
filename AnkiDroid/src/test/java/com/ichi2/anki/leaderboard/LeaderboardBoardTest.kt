// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.leaderboard

import org.junit.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeaderboardBoardTest {
    private val dayStart = LocalDateTime.of(2026, 12, 12, 4, 0)
    private val nobody = Viewer(country = "", friends = emptySet(), hidden = emptySet())

    private fun snapshot(reply: String = fixture()): Snapshot {
        val (people, leagues) = parseSync(reply, "u3")
        return Snapshot(people, leagues, dayStart, 1L)
    }

    private fun fixture() = javaClass.classLoader!!.getResource("leaderboard/leaderboard.json")!!.readText()

    private fun Leaderboard.Board.names() = rows.map { it.name }

    @Test
    fun `the sync reply parses every user and league row`() {
        val snap = snapshot()
        assertEquals(300, snap.people.size)
        assertEquals(361, snap.leagues.size)
        assertEquals("Gamma", snap.myLeague)
        assertTrue(snap.people.any { it.silver > 0 })
        assertTrue(snap.people.none { it.country == "Country" })
    }

    @Test
    fun `global board ranks today's users by the chosen sort`() {
        val board = snapshot().board("global", Sort.Reviews, nobody)
        assertEquals(34, board.total)
        assertEquals(listOf("u298", "u2", "u3"), board.names().take(3))
        assertEquals((1..34).toList(), board.rows.map { it.rank })
        assertTrue(board.rows.all { it.active })
        board.rows.zipWithNext().forEach { (a, b) -> assertTrue(a.reviews >= b.reviews) }
    }

    @Test
    fun `the current user's row is marked`() {
        val me = snapshot().board("global", Sort.Reviews, nobody).rows.single { it.me }
        assertEquals("u3", me.name)
        assertEquals(3, me.rank)
        assertEquals("Australia", me.country)
        assertEquals("Gamma", me.league)
    }

    @Test
    fun `a group board ignores spaces and puts idle members after active ones`() {
        val board = snapshot().board("group:The MoeWay", Sort.Reviews, nobody)
        assertEquals(40, board.total)
        assertEquals("u3", board.rows.first().name)
        assertEquals(5, board.rows.count { it.active })
        assertEquals("u19", board.rows[5].name)
        assertTrue(board.rows.drop(5).all { !it.active && it.reviews == 0 })
        assertTrue(board.rows.all { row -> row.groups.any { normal(it) == "TheMoeWay" } })
    }

    @Test
    fun `friends board holds me and my friends, idle friends included`() {
        val board = snapshot().board("friends", Sort.Reviews, nobody.copyWith(friends = setOf("u1", "u2")))
        assertEquals(listOf("u2", "u3", "u1"), board.names())
        assertFalse(board.rows.last().active)
    }

    @Test
    fun `country board uses the viewer's country`() {
        val board = snapshot().board("country", Sort.Reviews, nobody.copyWith(country = "Germany"))
        assertEquals(10, board.total)
        assertEquals(listOf("u243", "u280", "u5"), board.names().take(3))
        assertTrue(board.rows.all { it.country == "Germany" })
    }

    @Test
    fun `hidden users drop out but keep their rank`() {
        val board = snapshot().board("global", Sort.Reviews, nobody.copyWith(hidden = setOf("u298", "u3")))
        assertEquals(34, board.total)
        assertEquals(33, board.rows.size)
        assertEquals("u2" to 2, board.rows.first().let { it.name to it.rank })
        assertTrue(board.rows.any { it.me })
    }

    @Test
    fun `league board keeps rows with xp of that league`() {
        val league = snapshot().league("Delta", nobody)
        assertEquals(67, league.total)
        assertEquals(listOf("u4", "u114"), league.rows.take(2).map { it.name })
        assertTrue(league.rows.all { it.league == "Delta" && it.xp != 0 })
        assertEquals(
            "u3",
            snapshot()
                .league("Gamma", nobody)
                .rows
                .single { it.me }
                .name,
        )
    }

    @Test
    fun `countries rank by reviews today`() {
        val countries = snapshot().countries(nobody.copyWith(country = "Australia"))
        assertEquals(listOf("UnitedKingdom", "UnitedStates", "Australia"), countries.take(3).map { it.code })
        assertEquals(listOf("Australia"), countries.filter { it.mine }.map { it.code })
    }

    @Test
    fun `an empty reply gives an empty board`() {
        val snap = snapshot("[[],[]]")
        val board = snap.board("global", Sort.Reviews, nobody)
        assertEquals(0, board.total)
        assertTrue(board.rows.isEmpty())
        assertTrue(snap.league("Delta", nobody).rows.isEmpty())
        assertTrue(snap.countries(nobody).isEmpty())
        assertEquals("Delta", snap.myLeague)
        assertNull(snap.person("u3"))
    }

    @Test
    fun `zones split the top and bottom fifth`() {
        assertEquals(0, zone(1, 100, "Beta"))
        assertEquals(1, zone(50, 100, "Beta"))
        assertEquals(2, zone(100, 100, "Beta"))
        assertEquals(1, zone(1, 100, "Alpha"))
        assertEquals(1, zone(100, 100, "Delta"))
    }

    @Test
    fun `grades follow the shield bands`() {
        assertEquals(10 to "A+", grade(1, 100))
        assertEquals(20 to "A", grade(20, 100))
        assertEquals(100 to "F", grade(100, 100))
        assertEquals(30 to "B+", grade(3, 5))
    }

    @Test
    fun `home window centres on me when focused`() {
        val rows = (1..20).toList()
        assertEquals(listOf(8, 9, 10, 11, 12), Leaderboard.homeWindow(rows, 5, true) { it == 10 })
        assertEquals(listOf(1, 2, 3, 4, 5), Leaderboard.homeWindow(rows, 5, false) { it == 10 })
        assertEquals(listOf(16, 17, 18, 19, 20), Leaderboard.homeWindow(rows, 5, true) { it == 20 })
        assertEquals(listOf(1, 2), Leaderboard.homeWindow(listOf(1, 2), 5, true) { it == 2 })
    }

    @Test
    fun `milestones match the add-on`() {
        assertTrue(Achievements.isMilestone(7))
        assertTrue(Achievements.isMilestone(365))
        assertTrue(Achievements.isMilestone(111))
        assertFalse(Achievements.isMilestone(0))
        assertFalse(Achievements.isMilestone(8))
    }

    private fun Viewer.copyWith(
        country: String = this.country,
        friends: Set<String> = this.friends,
        hidden: Set<String> = this.hidden,
    ) = Viewer(country, friends, hidden)
}
