package com.example.nabdcoder.agent

import com.example.nabdcoder.providers.ChatCancellation
import com.example.nabdcoder.providers.ChatCompletion
import com.example.nabdcoder.providers.ChatRequestMessage
import com.example.nabdcoder.providers.ChatToolCall
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.nabdcoder.limits.UsageLimits

class AgentSessionRunnerTest {
    @Test
    fun rejectsTaskAbovePublishedCharacterLimitBeforeCallingModel() {
        val model = FakeModelGateway(mutableListOf())
        val events = mutableListOf<AgentSessionEvent>()

        AgentSessionRunner(model, FakeToolExecutor()).runTurn(
            providerId = "provider-test",
            conversation = mutableListOf(),
            task = "x".repeat(UsageLimits.MAX_TASK_CHARS + 1),
            cancellation = ChatCancellation(),
            emit = events::add,
        )

        assertTrue(events.contains(AgentSessionEvent.Failed(FailureKind.INVALID_TASK)))
        assertTrue(model.requests.isEmpty())
    }

    @Test
    fun stopsAfterMaximumToolCallsInOneTurn() {
        val calls = (1..(UsageLimits.MAX_TOOL_CALLS_PER_TURN + 1)).map { index ->
            ChatToolCall("call-$index", "read_file", "{}")
        }
        val model = FakeModelGateway(
            mutableListOf(ChatCompletion(ChatRequestMessage("assistant", null, toolCalls = calls))),
        )
        val tools = FakeToolExecutor()
        val events = mutableListOf<AgentSessionEvent>()

        AgentSessionRunner(model, tools).runTurn(
            providerId = "provider-test",
            conversation = mutableListOf(),
            task = "اقرأ ملفًا.",
            cancellation = ChatCancellation(),
            emit = events::add,
        )

        assertEquals(UsageLimits.MAX_TOOL_CALLS_PER_TURN, tools.calls.size)
        assertTrue(events.contains(AgentSessionEvent.Failed(FailureKind.SESSION_LIMIT)))
    }

    @Test
    fun completesReadOnlyConversationAndStopsAtLocalDiff() {
        val model = FakeModelGateway(
            mutableListOf(
                ChatCompletion(
                    ChatRequestMessage(
                        role = "assistant",
                        content = "سأقرأ الملف.",
                        toolCalls = listOf(ChatToolCall("call-read", "read_file", "{}")),
                    ),
                ),
                ChatCompletion(
                    ChatRequestMessage(
                        role = "assistant",
                        content = "سأجهز معاينة.",
                        toolCalls = listOf(ChatToolCall("call-propose", "propose_edit", "{}")),
                    ),
                ),
                ChatCompletion(ChatRequestMessage("assistant", "أعددت الفرق للمراجعة.")),
            ),
        )
        val tools = FakeToolExecutor()
        val runner = AgentSessionRunner(model, tools)
        val conversation = mutableListOf<ChatRequestMessage>()
        val events = mutableListOf<AgentSessionEvent>()

        runner.runTurn(
            providerId = "provider-test",
            conversation = conversation,
            task = "اقترح اختبارًا صغيرًا للملف.",
            cancellation = ChatCancellation(),
            emit = events::add,
        )

        val proposal = events.filterIsInstance<AgentSessionEvent.ProposalReady>().single().proposal
        assertEquals("src/Main.kt", proposal.path)
        assertTrue(proposal.diff.contains("-fun main() {}\n+fun main() { check(true) }"))
        assertTrue(events.any { it == AgentSessionEvent.Completed })
        assertEquals(3, model.requests.size)
        assertEquals(listOf("read_file", "propose_edit"), tools.calls)
        assertEquals(
            listOf("system", "user", "assistant", "tool", "assistant", "tool", "assistant"),
            conversation.map { it.role },
        )
        assertEquals(listOf("call-read", "call-propose"), conversation.filter { it.role == "tool" }.map { it.toolCallId })
        assertTrue(conversation.filter { it.role == "tool" }.last().content.orEmpty().contains("\"applied\":false"))
        assertEquals(3, events.filterIsInstance<AgentSessionEvent.ContentDelta>().size)
    }

    private class FakeModelGateway(
        private val replies: MutableList<ChatCompletion>,
    ) : AgentModelGateway {
        val requests = mutableListOf<List<ChatRequestMessage>>()

        override fun streamCompletion(
            providerId: String,
            messages: List<ChatRequestMessage>,
            tools: List<JSONObject>,
            cancellation: ChatCancellation,
            onContentDelta: (String) -> Unit,
        ): ChatCompletion {
            cancellation.throwIfCancelled()
            requests += messages
            val reply = replies.removeAt(0)
            reply.message.content?.let(onContentDelta)
            return reply
        }
    }

    private class FakeToolExecutor : AgentToolExecutor {
        val calls = mutableListOf<String>()

        override fun toolDefinitions(): List<JSONObject> = emptyList()

        override fun execute(call: ChatToolCall, onProposal: (ProposedEdit) -> Unit): String {
            calls += call.name
            return when (call.name) {
                "read_file" -> "{\"content\":\"fun main() {}\"}"
                "propose_edit" -> {
                    onProposal(
                        ProposedEdit(
                            path = "src/Main.kt",
                            diff = UnifiedDiff.create(
                                path = "src/Main.kt",
                                original = "fun main() {}\n",
                                proposed = "fun main() { check(true) }\n",
                                isNewFile = false,
                            ),
                            isNewFile = false,
                            originalContent = "fun main() {}\n",
                            proposedContent = "fun main() { check(true) }\n",
                        ),
                    )
                    "{\"applied\":false}"
                }
                else -> "{\"error\":\"Tool is not allowed.\"}"
            }
        }
    }
}
