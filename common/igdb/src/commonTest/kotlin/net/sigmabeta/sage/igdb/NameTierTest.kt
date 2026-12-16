package net.sigmabeta.sage.igdb

import kotlin.test.Test
import kotlin.test.assertEquals

class NameTierTest {
    @Test
    fun `case, accents, punctuation and ampersands don't matter`() {
        assertEquals(NameTier.EXACT, nameTier("Pokemon Black & White", "Pokémon Black and White"))
        assertEquals(NameTier.EXACT, nameTier("Kirby and the Amazing Mirror", "Kirby & the Amazing Mirror"))
        assertEquals(NameTier.EXACT, nameTier("Okami", "Ōkami"))
        assertEquals(NameTier.EXACT, nameTier("Guilty Gear -STRIVE-", "Guilty Gear: Strive"))
    }

    @Test
    fun `compatibility forms read as plain letters`() {
        assertEquals(listOf("final", "fantasy"), words("ﬁnal Ｆａｎｔａｓｙ"))
    }

    @Test
    fun `apostrophes join and ampersands read as and`() {
        assertEquals(listOf("chip", "n", "dale"), words("Chip 'n Dale"))
        assertEquals(listOf("rock", "and", "roll"), words("Rock&Roll"))
    }

    @Test
    fun `roman numerals and digits are equivalent`() {
        assertEquals(NameTier.EQUIVALENT, nameTier("Shining Force 2", "Shining Force II"))
        assertEquals(NameTier.EQUIVALENT, nameTier("Out Run", "OutRun"))
        assertEquals(NameTier.EQUIVALENT, nameTier("Super Ghouls 'n Ghosts", "Super Ghouls'n Ghosts"))
        assertEquals(
            NameTier.EQUIVALENT,
            nameTier("Devil May Cry V: Special Edition", "Devil May Cry 5: Special Edition"),
        )
    }

    @Test
    fun `a name within a longer one matches loosely`() {
        assertEquals(NameTier.CONTAINS, nameTier("DuckTales", "Disney's DuckTales"))
        assertEquals(NameTier.CONTAINS, nameTier("Sonic Spinball", "Sonic the Hedgehog: Spinball"))
        assertEquals(NameTier.CONTAINS, nameTier("Snipperclips", "Snipperclips: Cut It Out, Together!"))
    }

    @Test
    fun `a small part of a longer name isn't a match`() {
        assertEquals(NameTier.NONE, nameTier("Wii", "PokéPark Wii: Pikachu's Adventure"))
        assertEquals(NameTier.NONE, nameTier("X", "10 x 10"))
        assertEquals(NameTier.NONE, nameTier("Out Run", "Run Run Run"))
        assertEquals(NameTier.NONE, nameTier("Civilization IV", "4 Civilizations"))
        assertEquals(NameTier.NONE, nameTier("To the Moon", "Harvest Moon: One World"))
        assertEquals(NameTier.NONE, nameTier("Super Mario Kart", "Mario Kart Tour: Super Mario Kart Tour"))
    }

    @Test
    fun `an extra number is a different game`() {
        assertEquals(NameTier.NONE, nameTier("Gradius", "Gradius II"))
        assertEquals(NameTier.NONE, nameTier("Doom", "Doom 64"))
        assertEquals(NameTier.NONE, nameTier("Fall Guys: Ultimate Knockout", "Fall Guys: Ultimate Knockout - Season 2"))
        assertEquals(NameTier.NONE, nameTier("Pokémon Black & White", "Pokémon Black & White 3: Genesis"))
        assertEquals(NameTier.CONTAINS, nameTier("1943: The Battle of Midway", "1943"))
    }

    @Test
    fun `an empty name matches nothing`() {
        assertEquals(NameTier.NONE, nameTier("", "Doom"))
        assertEquals(NameTier.NONE, nameTier("Doom", "!!!"))
    }
}
