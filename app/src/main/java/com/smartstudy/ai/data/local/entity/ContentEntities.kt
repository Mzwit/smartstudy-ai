package com.smartstudy.ai.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smartstudy.ai.domain.model.CardKind
import com.smartstudy.ai.domain.model.ContentOrigin
import com.smartstudy.ai.domain.model.DocumentCategory
import com.smartstudy.ai.domain.model.DocumentStatus
import com.smartstudy.ai.domain.model.SyncState

@Entity(
    tableName = "documents",
    foreignKeys = [ForeignKey(ModuleEntity::class, ["id"], ["moduleId"], onDelete = CASCADE)],
    // The same file uploaded twice to one module is rejected by the content hash.
    indices = [Index("moduleId"), Index(value = ["moduleId", "sha256"], unique = true)],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val moduleId: String,
    val category: DocumentCategory,
    val fileName: String,
    val mimeType: String,
    val sha256: String,
    val sizeBytes: Long,
    /** Path inside the app's private files directory. */
    val localPath: String,
    val pageCount: Int = 0,
    val status: DocumentStatus = DocumentStatus.PENDING,
    val errorMessage: String? = null,
    val uploadedAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "document_pages",
    foreignKeys = [ForeignKey(DocumentEntity::class, ["id"], ["documentId"], onDelete = CASCADE)],
    indices = [Index(value = ["documentId", "pageNumber"], unique = true)],
)
data class DocumentPageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    /** Page for PDFs, slide for PPTX, 1-based. */
    val pageNumber: Int,
    val text: String,
    val ocrUsed: Boolean = false,
)

@Entity(
    tableName = "topics",
    foreignKeys = [
        ForeignKey(ModuleEntity::class, ["id"], ["moduleId"], onDelete = CASCADE),
        ForeignKey(TopicEntity::class, ["id"], ["parentTopicId"], onDelete = SET_NULL),
    ],
    indices = [Index("moduleId"), Index("parentTopicId"), Index(value = ["moduleId", "name"], unique = true)],
)
data class TopicEntity(
    @PrimaryKey val id: String,
    val moduleId: String,
    val name: String,
    val parentTopicId: String? = null,
    val updatedAt: Long,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "definitions",
    foreignKeys = [
        ForeignKey(TopicEntity::class, ["id"], ["topicId"], onDelete = CASCADE),
        ForeignKey(DocumentPageEntity::class, ["id"], ["sourcePageId"], onDelete = SET_NULL),
    ],
    indices = [Index("topicId"), Index("sourcePageId"), Index(value = ["topicId", "term"], unique = true)],
)
data class DefinitionEntity(
    @PrimaryKey val id: String,
    val topicId: String,
    val term: String,
    val definition: String,
    val sourcePageId: String?,
    val origin: ContentOrigin,
    val updatedAt: Long,
)

@Entity(
    tableName = "learning_cards",
    foreignKeys = [
        ForeignKey(ModuleEntity::class, ["id"], ["moduleId"], onDelete = CASCADE),
        ForeignKey(TopicEntity::class, ["id"], ["topicId"], onDelete = SET_NULL),
        ForeignKey(DocumentPageEntity::class, ["id"], ["sourcePageId"], onDelete = SET_NULL),
    ],
    indices = [
        Index("moduleId"), Index("topicId"), Index("sourcePageId"), Index("bookmarked"),
        Index(value = ["moduleId", "question"], unique = true),
    ],
)
data class LearningCardEntity(
    @PrimaryKey val id: String,
    val moduleId: String,
    val topicId: String?,
    val kind: CardKind,
    val question: String,
    val answer: String,
    val example: String? = null,
    /** Comma-separated exam terms to highlight in the answer. */
    val keyTerms: String = "",
    val sourcePageId: String? = null,
    /** Human-readable source, for example "Lecture 3, slide 12". Null for AI/sample content. */
    val sourceLabel: String? = null,
    val origin: ContentOrigin,
    val bookmarked: Boolean = false,
    val reportedIncorrect: Boolean = false,
    val reportNote: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "flashcards",
    foreignKeys = [
        ForeignKey(ModuleEntity::class, ["id"], ["moduleId"], onDelete = CASCADE),
        ForeignKey(TopicEntity::class, ["id"], ["topicId"], onDelete = SET_NULL),
        ForeignKey(DocumentPageEntity::class, ["id"], ["sourcePageId"], onDelete = SET_NULL),
    ],
    indices = [Index("moduleId"), Index("topicId"), Index("sourcePageId"), Index(value = ["moduleId", "front"], unique = true)],
)
data class FlashcardEntity(
    @PrimaryKey val id: String,
    val moduleId: String,
    val topicId: String?,
    val front: String,
    val back: String,
    val sourcePageId: String?,
    val origin: ContentOrigin,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)
