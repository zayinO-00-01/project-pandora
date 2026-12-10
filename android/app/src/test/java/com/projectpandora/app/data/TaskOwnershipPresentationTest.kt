package com.projectpandora.app.data

import org.junit.Assert.*
import org.junit.Test

class TaskOwnershipPresentationTest {
    @Test fun sameTitleDoesNotMergeCreatorAndResponsibility() {
        val created = task(21, 3, 4)
        val assigned = task(22, 5, 4).copy(assigneeIds = listOf(4, 3))
        val self = task(23, 3, 3)
        val unrelated = task(24, 4, 5)
        val tasks = listOf(created, assigned, self, unrelated)
        assertEquals(setOf(21L, 23L), visibleRelatedTasks(tasks, 3, TaskOwnership.CREATED).map { it.id }.toSet())
        assertEquals(setOf(22L, 23L), visibleRelatedTasks(tasks, 3, TaskOwnership.ASSIGNED).map { it.id }.toSet())
        assertEquals(setOf(21L, 22L, 23L), visibleRelatedTasks(tasks, 3).map { it.id }.toSet())
    }

    @Test fun hidesOnlyUnchangedSingleAssigneeDemoTemplates() {
        val demo = task(21, 3, 3, "项目执行 · 梳理本周交付清单", "演示任务：梳理本周交付清单。")
        val genuine = listOf(
            demo.copy(id = 22, detail = "实际工作"),
            demo.copy(id = 23, title = "改过的任务 · 梳理本周交付清单"),
            demo.copy(id = 24, assigneeIds = listOf(3L, 4L)),
            demo.copy(id = 25, createdBy = 4)
        )
        val tasks = listOf(demo) + genuine
        assertEquals(genuine.map { it.id }.toSet(), visibleRelatedTasks(tasks, 3).map { it.id }.toSet())
        assertEquals(genuine.map { it.id }.toSet(), visibleBoardTasks(tasks, 3).map { it.id }.toSet())
    }

    @Test fun roleExampleOnlyPrefillsUnusedDraft() {
        val draft = TaskDispatchBuffer("http://localhost:8080", 3, assigneeId = 3)
        val example = requireNotNull(taskRoleExample("STAFF"))
        val filled = requireNotNull(prefillTaskExample(draft, example))
        assertEquals(example.title, filled.title)
        assertEquals(example.detail, filled.detail)
        assertEquals(draft, filled.copy(title = "", detail = ""))
        assertNull(prefillTaskExample(draft.copy(title = "已写好的工作"), example))
        assertNull(prefillTaskExample(draft.copy(dueDate = "2026-12-10 19:30"), example))
        assertNull(prefillTaskExample(draft.copy(taskId = 1), example))
    }

    private fun task(id: Long, creator: Long, assignee: Long, title: String = "同名任务", detail: String = "") =
        DispatchTask(id, title, detail, "normal", "todo", null, null, "", creator, assignee,
            "创建者", "责任人", "2026-12-10T00:00:00Z", "2026-12-10T00:00:00Z")
}
