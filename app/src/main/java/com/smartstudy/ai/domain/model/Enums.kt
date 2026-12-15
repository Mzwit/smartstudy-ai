package com.smartstudy.ai.domain.model

/** How the student rated their recall after seeing an answer. */
enum class Rating { AGAIN, DIFFICULT, GOOD, EASY }

/** Memory status shown on every card and question. */
enum class MemoryStatus { NEW, LEARNING, UNDERSTOOD, NEEDS_REVISION, MASTERED }

/**
 * Where a piece of learning content came from. The UI must label anything that is not
 * LECTURE_MATERIAL or PAST_PAPER so AI content is never mistaken for lecturer content.
 */
enum class ContentOrigin {
    LECTURE_MATERIAL, PAST_PAPER, AI_GENERATED, STUDENT_NOTE, SAMPLE,
    /** Made by rules from the student's notes (no AI); labelled "Practice from your notes". */
    PRACTICE_FROM_NOTES,
}

/** The 14 examination question classes from the specification. */
enum class QuestionType {
    DEFINITION, SHORT_ANSWER, EXPLAIN, COMPARE, MULTIPLE_CHOICE, TRUE_FALSE,
    PROGRAMMING, CODE_DEBUGGING, CODE_COMPLETION, ALGORITHM_DESIGN, SQL_QUERY,
    NETWORK_CONFIGURATION, SCENARIO, MATHEMATICAL;

    val slot: ChallengeSlot
        get() = when (this) {
            DEFINITION -> ChallengeSlot.DEFINITION
            SHORT_ANSWER, EXPLAIN -> ChallengeSlot.SHORT_EXPLANATION
            COMPARE -> ChallengeSlot.COMPARISON
            MULTIPLE_CHOICE, TRUE_FALSE -> ChallengeSlot.MULTIPLE_CHOICE
            PROGRAMMING, CODE_DEBUGGING, CODE_COMPLETION, ALGORITHM_DESIGN, SQL_QUERY,
            NETWORK_CONFIGURATION, MATHEMATICAL -> ChallengeSlot.PRACTICAL
            SCENARIO -> ChallengeSlot.SCENARIO
        }
}

/** The six buckets of the daily challenge table. */
enum class ChallengeSlot { DEFINITION, SHORT_EXPLANATION, COMPARISON, MULTIPLE_CHOICE, PRACTICAL, SCENARIO }

/** Kind of short learning card. */
enum class CardKind { DEFINITION, CONCEPT, FORMULA, ALGORITHM, CODE_EXAMPLE, COMPARISON, PROCEDURE, ADVANTAGES }

/** Folder a document sits in inside a module. */
enum class DocumentCategory { LECTURE_MATERIAL, PAST_PAPER, MARKING_GUIDE, ASSIGNMENT, PERSONAL_NOTE, COURSE_OUTLINE, STUDY_GUIDE }

enum class DocumentStatus { PENDING, EXTRACTING, EXTRACTED, ANALYSED, FAILED }

enum class SyncState { LOCAL, DIRTY, SYNCED }

/** Item types that share one spaced-repetition table. */
enum class ReviewItemType { LEARNING_CARD, FLASHCARD, EXAM_QUESTION }

enum class ChallengeStatus { NOT_STARTED, IN_PROGRESS, COMPLETED, CATCH_UP }

enum class ChallengeItemStatus { PENDING, ANSWERED, SKIPPED }
