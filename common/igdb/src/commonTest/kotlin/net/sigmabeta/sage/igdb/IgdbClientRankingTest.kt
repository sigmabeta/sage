package net.sigmabeta.sage.igdb

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IgdbClientRankingTest {
    @Test
    fun `exact name match beats IGDB relevance order`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Xenoblade Chronicles 3: Future Redeemed","slug":"xc3-fr","platforms":[{"id":130}]},
                {"id":191411,"name":"Xenoblade Chronicles 3","slug":"xenoblade-chronicles-3","platforms":[{"id":130}]}
            ]"""
        }
        val game = igdb.client().findGame("Xenoblade Chronicles 3")
        assertEquals("191411", game?.id)
        assertEquals("https://www.igdb.com/games/xenoblade-chronicles-3", game?.url)
    }

    @Test
    fun `release year and platform names come through`() = runTest {
        val igdb = FakeIgdb {
            """[{"id":673,"name":"Doom","slug":"doom","first_release_date":755222400,
                "platforms":[{"id":6,"abbreviation":"PC"},{"id":19,"abbreviation":"SNES"},{"id":999,"name":"Odd"}]}]"""
        }
        val game = igdb.client().findGame("Doom")
        assertEquals(1993, game?.releaseYear)
        assertEquals(listOf("PC", "SNES", "Odd"), game?.platformNames)
        assertEquals(listOf(6, 19, 999), game?.platformIds)
    }

    @Test
    fun `release year is the UTC year`() = runTest {
        // 1999-12-31T23:30:00Z: a zone east of UTC would already be in 2000.
        val igdb = FakeIgdb { """[{"id":1,"name":"Doom","slug":"doom","first_release_date":946683000}]""" }
        assertEquals(1999, igdb.client().findGame("Doom")?.releaseYear)
    }

    @Test
    fun `name match beats platform overlap`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Assassin's Creed Odyssey: The Fate of Atlantis - Episode 2","slug":"ac",
                    "platforms":[{"id":6}]},
                {"id":2,"name":"Hades II","slug":"hades-ii","platforms":[{"id":167}]}
            ]"""
        }
        assertEquals("2", igdb.client().findGame("Hades II", setOf(6))?.id)
    }

    @Test
    fun `platform overlap decides between equally good names`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Doom","slug":"doom","platforms":[{"id":6}]},
                {"id":2,"name":"Doom","slug":"doom--2","platforms":[{"id":19}]}
            ]"""
        }
        assertEquals("2", igdb.client().findGame("Doom", setOf(19))?.id)
    }

    @Test
    fun `search returns every matching result, best first`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":3,"name":"Doom II","slug":"doom-ii","platforms":[{"id":6}]},
                {"id":2,"name":"Doom (SNES)","slug":"doom-snes","platforms":[{"id":19}]},
                {"id":4,"name":"Doomsday Warrior","slug":"doomsday-warrior","platforms":[{"id":19}]},
                {"id":1,"name":"Doom","slug":"doom","platforms":[{"id":6}]}
            ]"""
        }
        // Doom II (a sequel) and Doomsday Warrior (another name) aren't matches at all.
        assertEquals(listOf("2", "1"), igdb.client().searchGames("Doom", setOf(19)).map { it.id })
    }

    @Test
    fun `among same-named games the well-known main game wins over ports and remasters`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":206320,"name":"Chrono Trigger","slug":"chrono-trigger--3","game_type":9,"total_rating_count":25,
                    "platforms":[{"id":6}]},
                {"id":263447,"name":"Chrono Trigger","slug":"chrono-trigger--5","game_type":11,"platforms":[{"id":55}]},
                {"id":1802,"name":"Chrono Trigger","slug":"chrono-trigger","game_type":0,"total_rating_count":1393,
                    "platforms":[{"id":19}]}
            ]"""
        }
        assertEquals("1802", igdb.client().findGame("Chrono Trigger")?.id)
    }

    @Test
    fun `mods and DLC lose even when they are on the wanted platform`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Final Fantasy IV","slug":"ff4-mod","game_type":5,"platforms":[{"id":19}]},
                {"id":2,"name":"Final Fantasy IV","slug":"ff4","game_type":0,"platforms":[{"id":37}]}
            ]"""
        }
        assertEquals("2", igdb.client().findGame("Final Fantasy IV", setOf(19))?.id)
    }

    @Test
    fun `unrelated names are not matches`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"PokéPark Wii: Pikachu's Adventure","slug":"pokepark"},
                {"id":2,"name":"10 x 10","slug":"10-x-10"}
            ]"""
        }
        assertNull(igdb.client().findGame("Wii"))
    }

    @Test
    fun `a pair title falls back to its first half`() = runTest {
        val igdb = FakeIgdb { body ->
            if ("search \"Pokémon X\";" in body) """[{"id":9,"name":"Pokémon X","slug":"pokemon-x"}]""" else "[]"
        }
        assertEquals("9", igdb.client().findGame("Pokémon X & Y")?.id)
    }

    @Test
    fun `searches again on the wanted platforms when nothing matching is on them`() = runTest {
        val igdb = FakeIgdb { body ->
            if ("platforms = (33)" in body) {
                """[{"id":2,"name":"Tetris","slug":"tetris--2","platforms":[{"id":33}]}]"""
            } else {
                """[{"id":1,"name":"Tetris","slug":"tetris--21","platforms":[{"id":82}]}]"""
            }
        }
        assertEquals("2", igdb.client().findGame("Tetris", setOf(33))?.id)
        assertTrue("where game_type = (0,2,3,4,8,9,10,11) & platforms = (33);" in igdb.queries.last())
    }

    @Test
    fun `searches again without DLC-like entries when they bury the game`() = runTest {
        val igdb = FakeIgdb { body ->
            if ("game_type = (" in body) {
                """[{"id":1,"name":"Genshin Impact","slug":"genshin-impact","game_type":0,"first_release_date":1}]"""
            } else {
                """[{"id":2,"name":"Genshin Impact: Roses and Muskets","slug":"gi-update","game_type":14}]"""
            }
        }
        assertEquals("1", igdb.client().findGame("Genshin Impact")?.id)
    }

    @Test
    fun `a good match on the first search needs no filtered search`() = runTest {
        val igdb = FakeIgdb { """[{"id":1,"name":"Doom","slug":"doom","platforms":[{"id":6}]}]""" }
        igdb.client().findGame("Doom", setOf(6))
        assertEquals(1, igdb.queries.size)
    }

    @Test
    fun `editions and unreleased games lose to the released original`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Max Payne 2","slug":"remake","game_type":8,"platforms":[{"id":6}]},
                {"id":2,"name":"Max Payne 2","slug":"ce","game_type":0,"version_parent":3,"first_release_date":1,
                    "platforms":[{"id":6}]},
                {"id":3,"name":"Max Payne 2","slug":"max-payne-2","game_type":0,"first_release_date":2}
            ]"""
        }
        assertEquals("3", igdb.client().findGame("Max Payne 2", setOf(6))?.id)
    }

    @Test
    fun `a longer title on the wanted platform beats an exact one elsewhere`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Batman","slug":"batman--2","first_release_date":1,"platforms":[{"id":15}]},
                {"id":2,"name":"Batman: The Video Game","slug":"batman-nes","first_release_date":1,"platforms":[{"id":18}]}
            ]"""
        }
        assertEquals("2", igdb.client().findGame("Batman", setOf(18))?.id)
    }

    @Test
    fun `alternative names count as the game's name`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Final Fantasy VI","slug":"ff6-pr","first_release_date":2,"platforms":[{"id":6}]},
                {"id":2,"name":"Final Fantasy III","slug":"ff3-us","first_release_date":1,"platforms":[{"id":19}],
                    "alternative_names":[{"name":"Final Fantasy VI"}]}
            ]"""
        }
        assertEquals("2", igdb.client().findGame("Final Fantasy VI", setOf(19))?.id)
    }

    @Test
    fun `a primary name beats the same name listed as another game's alternative`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Wizards & Warriors","slug":"ww","first_release_date":1,"total_rating_count":18,
                    "platforms":[{"id":18}],"alternative_names":[{"name":"Ironsword: Wizards & Warriors II"}]},
                {"id":2,"name":"Ironsword: Wizards & Warriors II","slug":"ironsword","first_release_date":2,
                    "total_rating_count":8,"platforms":[{"id":18}]}
            ]"""
        }
        assertEquals("2", igdb.client().findGame("Ironsword: Wizards & Warriors II", setOf(18))?.id)
    }

    @Test
    fun `being on more of the wanted platform ids doesn't count extra`() = runTest {
        val igdb = FakeIgdb {
            """[
                {"id":1,"name":"Pokémon Sun and Moon Special Demo Version","slug":"demo","first_release_date":1,
                    "platforms":[{"id":37},{"id":137}]},
                {"id":2,"name":"Pokémon Sun","slug":"pokemon-sun","first_release_date":1,"platforms":[{"id":37}]}
            ]"""
        }
        assertEquals("2", igdb.client().findGame("Pokémon Sun & Moon", setOf(37, 137))?.id)
    }

    @Test
    fun `cover art comes through as an image url`() = runTest {
        val igdb = FakeIgdb {
            """[{"id":1802,"name":"Chrono Trigger","slug":"chrono-trigger","cover":{"image_id":"co3plw"}}]"""
        }
        val game = igdb.client().findGame("Chrono Trigger")
        assertEquals("co3plw", game?.coverImageId)
        assertEquals("https://images.igdb.com/igdb/image/upload/t_cover_big_2x/co3plw.jpg", game?.coverUrl)
        assertEquals("https://images.igdb.com/igdb/image/upload/t_thumb/co3plw.jpg", igdbImageUrl("co3plw", "t_thumb"))
    }

    @Test
    fun `a game without cover art has no cover url`() = runTest {
        val igdb = FakeIgdb { """[{"id":1,"name":"Doom","slug":"doom"}]""" }
        assertNull(igdb.client().findGame("Doom")?.coverUrl)
    }

    @Test
    fun `falls back to simplified names when the full name has no results`() = runTest {
        val igdb = FakeIgdb { body ->
            if ("\"Chrono Trigger\"" in body) """[{"id":7,"name":"Chrono Trigger","slug":"chrono-trigger"}]""" else "[]"
        }
        val game = igdb.client().findGame("Chrono Trigger (USA)")
        assertEquals("7", game?.id)
        assertTrue("search \"Chrono Trigger\";" in igdb.queries.last())
    }

    @Test
    fun `the last fallback keeps only letters, digits and spaces`() = runTest {
        val igdb = FakeIgdb { "[]" }
        igdb.client().findGame("Nothing: Here!")
        val searched = igdb.queries.map { it.substringAfter("search \"").substringBefore("\";") }.distinct()
        assertEquals(listOf("Nothing: Here!", "Nothing Here"), searched)
    }

    @Test
    fun `no results under any spelling is null`() = runTest {
        assertNull(FakeIgdb { "[]" }.client().findGame("Nothing: Here!"))
    }

    @Test
    fun `quotes and backslashes in names are escaped`() = runTest {
        val igdb = FakeIgdb { "[]" }
        igdb.client().findGame("""The "Game" \ Two""")
        assertTrue("""search "The \"Game\" \\ Two";""" in igdb.queries.first())
    }

    @Test
    fun `fetches a game by numeric id or by slug`() = runTest {
        val igdb = FakeIgdb { body ->
            when {
                "where id = 1802;" in body -> """[{"id":1802,"name":"Chrono Trigger","slug":"chrono-trigger"}]"""

                """where slug = "chrono-trigger";""" in body ->
                    """[{"id":1802,"name":"Chrono Trigger","slug":"chrono-trigger"}]"""

                else -> "[]"
            }
        }
        val client = igdb.client()
        assertEquals("chrono-trigger", client.fetchGame("1802")?.slug)
        assertEquals("1802", client.fetchGame("chrono-trigger")?.id)
        assertNull(client.fetchGame("no-such-game"))
        assertTrue(igdb.queries.all { it.startsWith("fields id,name,slug,first_release_date,") })
    }
}
