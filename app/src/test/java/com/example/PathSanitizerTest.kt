package com.example

import com.example.data.files.PathSanitizer
import com.example.data.files.SafFileScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PathSanitizerTest {

  @Test
  fun parseRepoIdentifier_acceptsOwnerRepoAndUrls() {
    val shortForm = PathSanitizer.parseRepoIdentifier("octocat/hello-world")
    assertNotNull(shortForm)
    assertEquals("octocat", shortForm?.owner)
    assertEquals("hello-world", shortForm?.name)

    val httpsUrl = PathSanitizer.parseRepoIdentifier("https://github.com/octocat/hello-world.git")
    assertNotNull(httpsUrl)
    assertEquals("octocat", httpsUrl?.owner)
    assertEquals("hello-world", httpsUrl?.name)

    val sshUrl = PathSanitizer.parseRepoIdentifier("git@github.com:octocat/my.app.git")
    assertNotNull(sshUrl)
    assertEquals("octocat", sshUrl?.owner)
    assertEquals("my.app", sshUrl?.name)
  }

  @Test
  fun parseRepoIdentifier_rejectsInvalidInputs() {
    assertNull(PathSanitizer.parseRepoIdentifier(""))
    assertNull(PathSanitizer.parseRepoIdentifier("onlyone"))
    assertNull(PathSanitizer.parseRepoIdentifier("a/b/c"))
    assertNull(PathSanitizer.parseRepoIdentifier("https://evil.example.com/user/repo"))
    assertNull(PathSanitizer.parseRepoIdentifier("../repo"))
  }

  @Test
  fun sanitizeRepoRelativePath_normalizesAndBlocksTraversal() {
    assertEquals(
      "docs/images/logo.png",
      PathSanitizer.sanitizeRepoRelativePath("/docs\\images//./logo.png/"),
    )

    val threw = runCatching {
      PathSanitizer.sanitizeRepoRelativePath("assets/../../secret.txt")
    }.isFailure
    assertTrue(threw)
  }

  @Test
  fun buildTargetRepoPath_joinsPrefixCleanly() {
    assertEquals(
      "uploads/src/Main.kt",
      PathSanitizer.buildTargetRepoPath("/uploads/", "src/Main.kt"),
    )
    assertEquals(
      "Main.kt",
      PathSanitizer.buildTargetRepoPath("   ", "Main.kt"),
    )
  }

  @Test
  fun resolveFolderRelativePath_handlesComputerVsWrapperModes() {
    // Computer mode (default): upload contents & subfolders without wrapper folder name
    val computerRel = PathSanitizer.resolveFolderRelativePath(
      relativePath = "src/App.kt",
      sourceFolderName = "MyPhoneFolder",
      includeSourceFolderName = false,
    )
    assertEquals("src/App.kt", computerRel)
    assertEquals("src/App.kt", PathSanitizer.buildTargetRepoPath("", computerRel))
    assertEquals("created-folder/src/App.kt", PathSanitizer.buildTargetRepoPath("created-folder", computerRel))

    // Optional wrapper mode: include picked folder name
    val wrapperRel = PathSanitizer.resolveFolderRelativePath(
      relativePath = "src/App.kt",
      sourceFolderName = "MyPhoneFolder",
      includeSourceFolderName = true,
    )
    assertEquals("MyPhoneFolder/src/App.kt", wrapperRel)
  }

  @Test
  fun detectSingleTopFolder_andHiddenSegments() {
    assertEquals(
      "my-project",
      PathSanitizer.detectSingleTopFolder(
        listOf("my-project/index.html", "my-project/src/Main.kt")
      ),
    )
    assertNull(
      PathSanitizer.detectSingleTopFolder(
        listOf("index.html", "src/Main.kt")
      ),
    )
    assertNull(
      PathSanitizer.detectSingleTopFolder(
        listOf("app/index.html", "docs/readme.md")
      ),
    )

    assertTrue(PathSanitizer.hasHiddenOrNoiseSegment("__MACOSX/my-project/._index.html"))
    assertTrue(PathSanitizer.hasHiddenOrNoiseSegment("my-project/.git/config"))
    assertFalse(PathSanitizer.hasHiddenOrNoiseSegment("my-project/src/Main.kt"))
  }

  @Test
  fun extractZipFromStream_extractsAndFiltersNoiseAndRejectsZipSlip() {
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("proj/"))
        zos.closeEntry()

        zos.putNextEntry(ZipEntry("proj/README.md"))
        zos.write("# Hello".toByteArray())
        zos.closeEntry()

        zos.putNextEntry(ZipEntry("proj/src/Main.kt"))
        zos.write("fun main() {}".toByteArray())
        zos.closeEntry()

        zos.putNextEntry(ZipEntry("__MACOSX/proj/._README.md"))
        zos.write("noise".toByteArray())
        zos.closeEntry()

        zos.putNextEntry(ZipEntry("proj/.git/HEAD"))
        zos.write("ref: refs/heads/main".toByteArray())
        zos.closeEntry()
      }
      baos.toByteArray()
    }

    val tempDir = Files.createTempDirectory("gitpush_zip_test").toFile()
    try {
      val records = SafFileScanner.extractZipFromStream(
        inputStream = ByteArrayInputStream(zipBytes),
        destinationDir = tempDir,
        skipHiddenFiles = true,
      )
      assertEquals(2, records.size)
      val paths = records.map { it.rawRelativePath }.sorted()
      assertEquals(listOf("proj/README.md", "proj/src/Main.kt"), paths)
      assertEquals("proj", PathSanitizer.detectSingleTopFolder(paths))
      assertTrue(records.all { it.file.exists() })

      // Verify Zip Slip rejection
      val evilZipBytes = ByteArrayOutputStream().use { baos ->
        ZipOutputStream(baos).use { zos ->
          zos.putNextEntry(ZipEntry("../../etc/passwd"))
          zos.write("bad".toByteArray())
          zos.closeEntry()
        }
        baos.toByteArray()
      }
      val failed = runCatching {
        SafFileScanner.extractZipFromStream(
          inputStream = ByteArrayInputStream(evilZipBytes),
          destinationDir = tempDir,
          skipHiddenFiles = true,
        )
      }.isFailure
      assertTrue(failed)
    } finally {
      tempDir.deleteRecursively()
    }
  }
}
