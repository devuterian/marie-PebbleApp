package coredevices.coreapp.agent.builtin_servlets.notes

internal actual fun notionTestToken(): String? = System.getenv("TESTS_NOTION_TOKEN")
