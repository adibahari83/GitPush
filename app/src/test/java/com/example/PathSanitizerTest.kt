package com.example

import com.example.data.files.PathSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
