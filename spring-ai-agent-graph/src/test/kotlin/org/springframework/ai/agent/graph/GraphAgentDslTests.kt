/*
 * Copyright 2023-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.ai.agent.graph

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.ai.agent.ExecutionContext
import org.springframework.ai.agent.ExecutionContextPropagation
import org.springframework.ai.agent.InteractionRequiredException
import org.springframework.ai.agent.ModelExecutionContext
import org.springframework.ai.agent.SelectionPolicy
import org.springframework.ai.agent.WeatherTools
import org.springframework.ai.agent.attributeKey
import org.springframework.ai.agent.graph.builtins.AgentNodes
import org.springframework.ai.agent.graph.builtins.ToolCallLoop
import org.springframework.ai.agent.graph.builtins.toolCallLoop
import org.springframework.ai.agent.model.SimpleModelAccessor
import org.springframework.ai.agent.test.ScriptedChatModel
import org.springframework.ai.chat.messages.SystemMessage
import org.springframework.ai.chat.messages.UserMessage
import org.springframework.ai.graph.graph
import org.springframework.core.ParameterizedTypeReference

/**
 * Tests for [graphAgent] and [modelGraphAgent].
 *
 * @author Sebastien Deleuze
 */
class GraphAgentDslTests {

	private val greeting = attributeKey<String>("greeting")

	@Test
	fun `graphAgent with nodes with and without context`() {
		lateinit var greet: org.springframework.ai.graph.Node<String, String>
		val agent: GraphAgent<String, String> = graphAgent {
			name("greeter")
			description("Greets people")
			attribute(greeting) { "Hello" }
			val trim = node<String, String>("trim") { it.trim() }
			greet = node("greet") { name, ctx -> "${ctx.getAttribute(greeting)} $name" }
			start then trim then greet then end
		}

		assertThat(agent.name).isEqualTo("greeter")
		assertThat(agent.description).isEqualTo("Greets people")
		assertThat(greet.contextType).isEqualTo(ExecutionContext::class.java)
		assertThat(agent.graph.inputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
		assertThat(agent.result("  Bob ").output()).isEqualTo("Hello Bob")
	}

	@Test
	fun `graphAgent with a parallel node combining outputs of different types`() {
		lateinit var stats: org.springframework.ai.graph.Node<String, Triple<Int, Int, String>>
		val agent = graphAgent<String, Triple<Int, Int, String>> {
			val length = node<String, Int>("length") { it.length }
			val words = node<String, Int>("words") { it.split(" ").size }
			val upper = node<String, String>("upper") { it.uppercase() }
			stats = parallel("stats", SelectionPolicy.all<Any>(), length, words, upper) {
				Triple(it[0] as Int, it[1] as Int, it[2] as String)
			}
			start then stats then end
		}

		assertThat(stats.outputType).isEqualTo(object : ParameterizedTypeReference<Triple<Int, Int, String>>() {})
		assertThat(agent.result("hello world").output()).isEqualTo(Triple(11, 2, "HELLO WORLD"))
	}

	@Test
	fun `modelGraphAgent with parallel nodes needing a model`() {
		val chatModel = ScriptedChatModel().replyWhen("a:", "A")
			.replyWhen("b:", "B")
		val agent = modelGraphAgent<String, String>(chatModel) {
			val a = node<String, String>("a") { input, ctx -> ctx.call(UserMessage("a: $input")).text.orEmpty() }
			val b = node<String, String>("b") { input, ctx -> ctx.call(UserMessage("b: $input")).text.orEmpty() }
			val both = parallel("both", SelectionPolicy.all(), a, b, propagation = ExecutionContextPropagation.FORKED)
			val join = node<List<String>, String>("join") { it.joinToString("") }
			start then both then join then end
		}

		assertThat(agent.result("x").output()).isEqualTo("AB")
		// A branch needing a model makes the node need one
		val ask = AgentNodes.builder("ask").inputType(String::class.java).outputType(String::class.java)
			.actionWithModel { input, ctx -> ctx.call(UserMessage(input)).text.orEmpty() }.build()
		assertThatIllegalStateException().isThrownBy {
			graphAgent<String, String> {
				val echo = node<String, String>("echo") { it }
				start then parallel("race", SelectionPolicy.first(), ask, echo) { it.filterNotNull().first() } then end
			}
		}.withMessageContaining("[race]")
	}

	@Test
	fun `graphAgent with parallel nodes selected by a policy`() {
		val agent = graphAgent<String, String> {
			val yes = node<String, String>("yes") { "yes" }
			val no = node<String, String>("no") { "no" }
			val alsoYes = node<String, String>("alsoYes") { "yes" }
			val vote = parallel("vote", SelectionPolicy.all(), yes, no, alsoYes) { votes ->
				votes.filterNotNull().groupingBy { it }.eachCount().maxBy { it.value }.key
			}
			val atLeastTwo = parallel("atLeastTwo", SelectionPolicy.first(2), yes, no, alsoYes,
					propagation = ExecutionContextPropagation.ISOLATED)
			val join = node<List<String>, String>("join") { it.size.toString() }
			start then vote then atLeastTwo then join then end
		}

		assertThat(agent.result("deploy?").output()).isEqualTo("2")
	}

	@Test
	fun `graphAgent with generic types`() {
		val agent = graphAgent<List<String>, Map<String, Int>> {
			val lengths = node<List<String>, Map<String, Int>>("lengths") { words -> words.associateWith { it.length } }
			start then lengths then end
		}

		assertThat(agent.graph.inputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(agent.graph.outputType).isEqualTo(object : ParameterizedTypeReference<Map<String, Int>>() {})
		assertThat(agent.result(listOf("a", "bcd")).output()).containsExactlyEntriesOf(mapOf("a" to 1, "bcd" to 3))
	}

	@Test
	fun `graphAgent with a node created outside of the DSL needing a model`() {
		assertThatIllegalStateException().isThrownBy {
			graphAgent<String, String> {
				val callModel = AgentNodes.callModel("callModel")
				start then callModel
				transformingEdge(callModel, end) { it.text.orEmpty() }
			}
		}.withMessageContaining("ModelGraphAgent")
	}

	@Test
	fun `modelGraphAgent with a node driving the model`() {
		val chatModel = ScriptedChatModel().replyWithToolCall("getWeather", """{"city":"Paris"}""")
			.reply("Sunny in Paris")
		val weatherTools = WeatherTools()
		lateinit var ask: org.springframework.ai.graph.Node<String, String>

		val agent: ModelGraphAgent<String, String> = modelGraphAgent(chatModel) {
			name("weather")
			tools(weatherTools)
			instructions("Answer briefly")
			ask = node("ask") { question, ctx ->
				var reply = ctx.call(UserMessage(question))
				if (reply.hasToolCalls()) {
					reply = ctx.call(ctx.executeToolCalls(reply.toolCalls))
				}
				reply.text.orEmpty()
			}
			start then ask then end
		}

		assertThat(agent.name).isEqualTo("weather")
		assertThat(ask.contextType).isEqualTo(ModelExecutionContext::class.java)
		assertThat(agent.result("Weather in Paris?").output()).isEqualTo("Sunny in Paris")
		assertThat(weatherTools.invocations).hasValue(1)
		assertThat(chatModel.lastPrompt().instructions.first()).isInstanceOf(SystemMessage::class.java)
		assertThat(chatModel.lastPrompt().instructions.first().text).isEqualTo("Answer briefly")
	}

	@Test
	fun `modelGraphAgent with built-in nodes`() {
		val chatModel = ScriptedChatModel().replyWithToolCall("getWeather", """{"city":"Paris"}""")
			.reply("Sunny in Paris")
		val weatherTools = WeatherTools()

		val agent = modelGraphAgent<String, String>(SimpleModelAccessor(chatModel)) {
			tools(weatherTools)
			val callModel = callModel("callModel")
			val executeToolCalls = executeToolCalls("executeToolCalls")
			val sendToolResults = sendToolResults("sendToolResults")
			start then callModel
			transformingEdge(callModel, executeToolCalls, condition = { it.hasToolCalls() }) { it.toolCalls }
			transformingEdge(callModel, end) { it.text.orEmpty() }
			executeToolCalls then sendToolResults
			transformingEdge(sendToolResults, executeToolCalls, condition = { it.hasToolCalls() }) { it.toolCalls }
			transformingEdge(sendToolResults, end) { it.text.orEmpty() }
		}

		assertThat(agent.result("Weather in Paris?").output()).isEqualTo("Sunny in Paris")
		assertThat(weatherTools.invocations).hasValue(1)
	}

	@Test
	fun `modelGraphAgent with a structured built-in node`() {
		val chatModel = ScriptedChatModel().reply("""["Paris","Lyon"]""")

		val agent = modelGraphAgent<String, List<String>>(chatModel) {
			val cities = callModelStructured<List<String>>("cities")
			start then cities
			transformingEdge(cities, end) { it.value() }
		}

		assertThat(agent.result("Two French cities?").output()).containsExactly("Paris", "Lyon")
	}

	@Test
	fun `graphAgent with a subAgent`() {
		val shout = graphAgent<String, String> {
			name("shout")
			start then node<String, String>("upper") { "${it.uppercase()}!" } then end
		}
		lateinit var delegated: org.springframework.ai.graph.Node<String, String>
		lateinit var isolated: org.springframework.ai.graph.Node<String, String>
		val agent = graphAgent<String, String> {
			delegated = subAgent("delegated", shout)
			isolated = subAgent("isolated", shout, ExecutionContextPropagation.ISOLATED)
			edge(start, delegated) { it.isNotEmpty() }
			edge(start, isolated)
			delegated then end
			isolated then end
		}

		assertThat(delegated.contextType).isEqualTo(ExecutionContext::class.java)
		assertThat(agent.result("hello").output()).isEqualTo("HELLO!")
		assertThat(agent.result("").output()).isEqualTo("!")
	}

	@Test
	fun `graphAgent with an interrupt`() {
		lateinit var approve: org.springframework.ai.graph.Node<String, List<String>>
		val agent = graphAgent<String, List<String>> {
			approve = interrupt("approve") { draft: String -> "Approve $draft?" }
			start then approve then end
		}

		assertThat(approve.inputType).isEqualTo(ParameterizedTypeReference.forType<String>(String::class.java))
		assertThat(approve.outputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(approve.contextType).isEqualTo(ExecutionContext::class.java)
		val ex = assertThrows<InteractionRequiredException> { agent.result("draft").output() }
		assertThat(ex.payload).isEqualTo("Approve draft?")
		assertThat(ex.path).isEqualTo("approve")
	}

	@Test
	fun `graphAgent with a subgraph`() {
		val trimAndCount = graph<String, Int> {
			start then node<String, String>("trim") { it.trim() } then node<String, Int>("length") { it.length } then end
		}
		val agent = graphAgent<String, Int> {
			start then subgraph("trimAndCount", trimAndCount) then end
		}

		assertThat(agent.result("  hello  ").output()).isEqualTo(5)
	}

	@Test
	fun `graphAgent with a subgraph needing a model`() {
		assertThatIllegalStateException().isThrownBy {
			graphAgent<String, String> {
				start then subgraph("loop", ToolCallLoop.create()) then end
			}
		}.withMessageContaining("ModelGraphAgent")
	}

	@Test
	fun `modelGraphAgent with a subgraph needing a model`() {
		val chatModel = ScriptedChatModel().replyWithToolCall("getWeather", """{"city":"Paris"}""")
			.reply("Sunny in Paris")
		val weatherTools = WeatherTools()

		val agent = modelGraphAgent<String, String>(chatModel) {
			tools(weatherTools)
			val loop = subgraph("loop", ToolCallLoop.create())
			start then loop then node<String, String>("shout") { "${it.uppercase()}!" } then end
		}

		assertThat(agent.result("Weather in Paris?").output()).isEqualTo("SUNNY IN PARIS!")
		assertThat(weatherTools.invocations).hasValue(1)
	}

	@Test
	fun `modelGraphAgent with a typed tool call loop`() {
		val chatModel = ScriptedChatModel().replyWithToolCall("getWeather", """{"city":"Paris"}""")
			.reply("""{"Paris":20}""")
		val weatherTools = WeatherTools()
		val graph = toolCallLoop<List<String>, Map<String, Int>>()
		val agent = ModelGraphAgent.builder(graph, chatModel).tools(weatherTools).build()

		assertThat(graph.inputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(agent.result(listOf("Paris")).output()).containsExactlyEntriesOf(mapOf("Paris" to 20))
		assertThat(chatModel.prompts.first().userMessage.text).isEqualTo("""["Paris"]""")
		assertThat(weatherTools.invocations).hasValue(1)
	}

	@Test
	fun `modelGraphAgent with a typed tool call loop and an input mapper`() {
		val chatModel = ScriptedChatModel().reply("Sunny everywhere")

		val agent = modelGraphAgent<List<String>, String>(chatModel) {
			start then subgraph("loop", toolCallLoop<List<String>, String> { "Weather in ${it.joinToString()}?" }) then end
		}

		assertThat(agent.result(listOf("Paris", "Lyon")).output()).isEqualTo("Sunny everywhere")
		assertThat(chatModel.lastPrompt().userMessage.text).isEqualTo("Weather in Paris, Lyon?")
	}

}
