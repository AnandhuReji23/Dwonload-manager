package com.turbo.download.download.engine

import com.turbo.download.download.validation.DownloadException
import com.turbo.download.download.validation.DownloadValidator
import com.turbo.download.domain.model.DownloadSegment
import com.turbo.download.storage.FinalizedFileResult
import com.turbo.download.storage.StorageManager
import java.io.File

data class AssemblyOutcome(
    val finalizedFile: FinalizedFileResult,
    val verifiedSha256: String?,
    val cryptographicMatch: Boolean?
)

class FileAssembler(
    private val validator: DownloadValidator,
    private val storageManager: StorageManager
) {

    suspend fun verifyAndFinalize(
        tempFile: File,
        desiredFilename: String,
        mimeType: String,
        expectedTotalBytes: Long,
        segments: List<DownloadSegment>,
        expectedSha256: String?,
        customTreeUri: String?
    ): AssemblyOutcome {
        val verification = validator.verifyCompletedTempFile(
            tempFile = tempFile,
            expectedTotalBytes = expectedTotalBytes,
            segments = segments,
            expectedSha256 = expectedSha256
        )

        if (!verification.isValid) {
            throw DownloadException.IntegrityFailure(
                verification.failureReason ?: "Downloaded file failed integrity verification."
            )
        }

        val finalized = storageManager.finalizeDownload(
            tempFile = tempFile,
            desiredFilename = desiredFilename,
            mimeType = mimeType,
            customTreeUri = customTreeUri
        )

        return AssemblyOutcome(
            finalizedFile = finalized,
            verifiedSha256 = verification.computedSha256,
            cryptographicMatch = verification.cryptographicMatch
        )
    }
}
