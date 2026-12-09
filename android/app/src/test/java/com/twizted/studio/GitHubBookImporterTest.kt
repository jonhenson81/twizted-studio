package com.twizted.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class GitHubBookImporterTest {
    @Test
    fun numberedStoryBibleFoldersMapToTheirStudioSections() {
        assertEquals(BookImportSection.CHARACTER, GitHubBookImporter.classify("06-CHARACTERS/Iris-Calder.md"))
        assertEquals(BookImportSection.LOCATION, GitHubBookImporter.classify("07-LOCATIONS/Morrow-Court.md"))
        assertEquals(BookImportSection.LORE, GitHubBookImporter.classify("01-COSMOLOGY/The-Cascade.md"))
        assertEquals(BookImportSection.LORE, GitHubBookImporter.classify("02-ORIGIN-EARTH/World-Overview.md"))
        assertEquals(BookImportSection.LORE, GitHubBookImporter.classify("08-FACTIONS-AND-INSTITUTIONS/Directorate.md"))
    }

    @Test
    fun manuscriptChaptersAreSeparatedFromPlanningDocuments() {
        assertEquals(
            BookImportSection.IDEA,
            GitHubBookImporter.classify("11-MANUSCRIPT/BOOK-ONE/01-Chapters/CH001-The-Other-Morning.md")
        )
        assertEquals(
            BookImportSection.CHAPTER,
            GitHubBookImporter.classify("11-MANUSCRIPT/BOOK-ONE/02-Final-Chapters/CH001-The-Other-Morning.md")
        )
        assertEquals(
            BookImportSection.IDEA,
            GitHubBookImporter.classify("11-MANUSCRIPT/BOOK-ONE/02-Final-Chapters/README.md")
        )
        assertEquals(
            BookImportSection.IDEA,
            GitHubBookImporter.classify("11-MANUSCRIPT/BOOK-ONE/00-Book-One-Chapter-Outline.md")
        )
        assertEquals(
            BookImportSection.IDEA,
            GitHubBookImporter.classify("00-PROJECT/Book-One-Character-Arcs-and-Knowledge.md")
        )
    }

    @Test
    fun sectionReadmesStayWithTheirParentCategory() {
        assertEquals(BookImportSection.LORE, GitHubBookImporter.classify("01-COSMOLOGY/README.md"))
        assertEquals(BookImportSection.CHARACTER, GitHubBookImporter.classify("06-CHARACTERS/README.md"))
        assertEquals(BookImportSection.METADATA, GitHubBookImporter.classify("README.md"))
    }

    @Test
    fun unclaimedStoryBibleReferenceAndContinuitySectionsArePreserved() {
        assertEquals(
            BookImportSection.LORE,
            GitHubBookImporter.classify("03-PEOPLES-AND-SPECIES/README.md")
        )
        assertEquals(
            BookImportSection.LORE,
            GitHubBookImporter.classify("05-MAGIC-AND-ABILITIES/README.md")
        )
        assertEquals(
            BookImportSection.LOCATION,
            GitHubBookImporter.classify("12-REFERENCE-ATLAS/Origin-Earth-Map-Notes.md")
        )
        assertEquals(
            BookImportSection.LORE,
            GitHubBookImporter.classify("12-REFERENCE-ATLAS/README.md")
        )
        assertEquals(
            BookImportSection.IDEA,
            GitHubBookImporter.classify("11-MANUSCRIPT/BOOK-ONE/05-Continuity/Timeline-and-Dates.md")
        )
        assertEquals(
            BookImportSection.DRAFT,
            GitHubBookImporter.classify("11-MANUSCRIPT/BOOK-ONE/06-Revision-History/Revision-Log.md")
        )
    }
}
