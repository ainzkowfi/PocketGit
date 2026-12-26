package com.example.data.git

import com.example.core.common.SecurityUtils
import com.example.domain.model.GitError
import org.eclipse.jgit.api.errors.CheckoutConflictException
import org.eclipse.jgit.api.errors.InvalidRemoteException
import org.eclipse.jgit.api.errors.TransportException
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException

object GitErrorMapper {
    fun map(throwable: Throwable): GitError {
        if (throwable is CancellationException) {
            return GitError.Cancelled()
        }
        if (throwable is SecurityException) {
            return GitError.SafPermissionLost("Folder access was revoked. Re-link your mirror folder.")
        }
        val rawMsg = SecurityUtils.scrubTokens(throwable.message ?: throwable.javaClass.simpleName)
        val lower = rawMsg.lowercase()

        return when {
            lower.contains("enospc") || lower.contains("no space left") ->
                GitError.StorageFull("Not enough storage space on device.")
            throwable is CheckoutConflictException ->
                GitError.DirtyWorkingTree("Commit or discard uncommitted changes before switching branches.")
            throwable is InvalidRemoteException ->
                GitError.Validation("Invalid remote HTTPS repository URL.")
            throwable is TransportException -> when {
                lower.contains("401") || lower.contains("403") || lower.contains("not authorized") || lower.contains("auth") || lower.contains("credentials") ->
                    GitError.AuthFailed("Authentication failed. Check or update your Personal Access Token.")
                lower.contains("404") || lower.contains("not found") ->
                    GitError.Validation("Repository not found or token lacks access.")
                lower.contains("cancel") ->
                    GitError.Cancelled()
                else ->
                    GitError.Network("Network error: $rawMsg")
            }
            lower.contains("non-fast-forward") || lower.contains("rejected") ->
                GitError.NonFastForward("Remote history has diverged. Fetch first to inspect remote commits.")
            throwable is UnknownHostException ->
                GitError.Network("Cannot reach remote host. Check your internet connection.")
            throwable is IOException && lower.contains("cancel") ->
                GitError.Cancelled()
            else ->
                GitError.Unknown(rawMsg.ifBlank { "Unexpected Git error occurred." })
        }
    }
}
