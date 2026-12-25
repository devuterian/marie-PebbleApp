package coredevices.coreapp.agent.builtin_servlets.notes

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv

@OptIn(ExperimentalForeignApi::class)
internal actual fun notionTestToken(): String? = getenv("TESTS_NOTION_TOKEN")?.toKString()
