package com.example

import com.example.domain.git.PatchApplyStepResult
import com.example.domain.git.PatchParser
import com.example.domain.git.UnifiedPatchApplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PatchApplierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appliesLfPatchToCrlfFileAndPreservesCrlf() {
        val repo = tempFolder.newFolder("repo_crlf")
        val target = File(repo, "OnLogin.txt")
        target.writeText("line1\r\nline2\r\nline3\r\nline4\r\n")

        val patch = """
            diff --git a/OnLogin.txt b/OnLogin.txt
            --- a/OnLogin.txt
            +++ b/OnLogin.txt
            @@ -1,4 +1,5 @@
             line1
            -line2
            +line2-updated
            +line2-extra
             line3
             line4
        """.trimIndent() + "\n"

        val parsed = PatchParser.parse(patch, "fix.patch")
        assertTrue(parsed.errorMessage, parsed.isValid)

        val res = UnifiedPatchApplier.apply(repo.canonicalFile, parsed.patches)
        assertTrue(res is PatchApplyStepResult.Success)
        assertEquals("line1\r\nline2-updated\r\nline2-extra\r\nline3\r\nline4\r\n", target.readText())
    }

    @Test
    fun appliesHunkWithShiftedOffsetAndStrippedBlankContext() {
        val repo = tempFolder.newFolder("repo_offset")
        val target = File(repo, "script.rsc")
        target.writeText("hdr1\nhdr2\nhdr3\na\n\nb\nc\n")

        val patch = """
            diff --git a/script.rsc b/script.rsc
            --- a/script.rsc
            +++ b/script.rsc
            @@ -1,4 +1,4 @@
             a

            -b
            +b-new
             c
        """.trimIndent() + "\n"

        val parsed = PatchParser.parse(patch)
        assertTrue(parsed.errorMessage, parsed.isValid)

        val res = UnifiedPatchApplier.apply(repo.canonicalFile, parsed.patches)
        assertTrue(res is PatchApplyStepResult.Success)
        assertEquals("hdr1\nhdr2\nhdr3\na\n\nb-new\nc\n", target.readText())
    }

    @Test
    fun detectsAlreadyAppliedPatch() {
        val repo = tempFolder.newFolder("repo_already")
        val target = File(repo, "readme.md")
        target.writeText("# Title\nUpdated line\nEnd\n")

        val patch = """
            diff --git a/readme.md b/readme.md
            --- a/readme.md
            +++ b/readme.md
            @@ -1,3 +1,3 @@
             # Title
            -Old line
            +Updated line
             End
        """.trimIndent() + "\n"

        val parsed = PatchParser.parse(patch)
        assertTrue(parsed.isValid)

        val res = UnifiedPatchApplier.apply(repo.canonicalFile, parsed.patches)
        assertTrue(res is PatchApplyStepResult.Failure)
        val msg = (res as PatchApplyStepResult.Failure).message
        assertTrue("Expected already-applied message, got: $msg", msg.contains("already be applied"))
    }

    @Test
    fun rejectsTraversalAndGitPaths() {
        val bad1 = """
            diff --git a/../evil.txt b/../evil.txt
            --- a/../evil.txt
            +++ b/../evil.txt
            @@ -0,0 +1 @@
            +pwn
        """.trimIndent()
        assertFalse(PatchParser.parse(bad1).isValid)

        val bad2 = """
            diff --git a/.git/config b/.git/config
            --- a/.git/config
            +++ b/.git/config
            @@ -0,0 +1 @@
            +pwn
        """.trimIndent()
        assertFalse(PatchParser.parse(bad2).isValid)
    }

    @Test
    fun appliesMultiFileAddModifyDeleteAndTrailingWhitespace() {
        val repo = tempFolder.newFolder("repo_multi")
        File(repo, "mod.js").writeText("const a = 1;   \nconst b = 2;\n")
        File(repo, "del.txt").writeText("bye\n")

        val patch = """
            diff --git a/mod.js b/mod.js
            --- a/mod.js
            +++ b/mod.js
            @@ -1,2 +1,2 @@
             const a = 1;
            -const b = 2;
            +const b = 3;
            diff --git a/newdir/add.txt b/newdir/add.txt
            new file mode 100644
            --- /dev/null
            +++ b/newdir/add.txt
            @@ -0,0 +1,2 @@
            +hello
            +world
            diff --git a/del.txt b/del.txt
            deleted file mode 100644
            --- a/del.txt
            +++ /dev/null
            @@ -1,1 +0,0 @@
            -bye
        """.trimIndent() + "\n"

        val parsed = PatchParser.parse(patch)
        assertTrue(parsed.errorMessage, parsed.isValid)

        val res = UnifiedPatchApplier.apply(repo.canonicalFile, parsed.patches)
        assertTrue((res as? PatchApplyStepResult.Failure)?.message ?: "", res is PatchApplyStepResult.Success)
        assertEquals("const a = 1;   \nconst b = 3;\n", File(repo, "mod.js").readText())
        assertEquals("hello\nworld\n", File(repo, "newdir/add.txt").readText())
        assertFalse(File(repo, "del.txt").exists())
    }
}
