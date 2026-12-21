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

package org.springframework.ai.agent.graph;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;

/**
 * Extension of {@link ResumeState} for the innermost level of a resume state chain, whose
 * {@link #getName() name} is a node of the innermost graph, adding the last output
 * produced by that node, so that the walk resumes right after it.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public class NodeResumeState extends ResumeState {

	private final String name;

	/**
	 * The serialized representation of the output of the last successful node.
	 */
	private final JsonNode serializedNodeOutput;

	/**
	 * Create a node resume state, see {@link #forLeaf}.
	 * @param serializedConversation the serialized conversation of the context of the
	 * graph
	 * @param serializedStorage the serialized storage of the context of the graph
	 * @param nodeName the name of the last node that completed
	 * @param serializedNodeOutput the serialized output of that node
	 * @param usage the {@link org.springframework.ai.agent.ExecutionContext#getUsage()
	 * usage} of the context of the graph, if any
	 */
	@JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
	public NodeResumeState(@JsonProperty("serializedConversation") List<JsonNode> serializedConversation,
			@JsonProperty("serializedStorage") Map<String, JsonNode> serializedStorage,
			@JsonProperty("name") String nodeName, @JsonProperty("serializedNodeOutput") JsonNode serializedNodeOutput,
			@JsonProperty("usage") @JsonDeserialize(as = DefaultUsage.class) @Nullable Usage usage,
			@JsonProperty("serializedInputValue") JsonNode serializedInputValue) {
		super(serializedConversation, serializedStorage, usage, serializedInputValue);
		this.name = nodeName;
		this.serializedNodeOutput = serializedNodeOutput;
	}

	/**
	 * Create the resume state of the leaf graph node of the run.
	 * @param usage the {@link org.springframework.ai.agent.ExecutionContext#getUsage()
	 * usage} of the context of this level
	 * @param serializedInputValue the serialized input of the context of this level
	 */
	public static NodeResumeState forLeaf(String nodeName, JsonNode serializedNodeOutput,
			List<JsonNode> serializedConversation, Map<String, JsonNode> serializedStorage, @Nullable Usage usage,
			JsonNode serializedInputValue) {
		return new NodeResumeState(serializedConversation, serializedStorage, nodeName, serializedNodeOutput, usage,
				serializedInputValue);
	}

	/**
	 * Return the name of the last node that completed.
	 */
	public String getName() {
		return this.name;
	}

	/**
	 * Return the serialized output of the last node that completed, from which the walk
	 * resumes.
	 */
	public JsonNode getSerializedNodeOutput() {
		return this.serializedNodeOutput;
	}

	@Override
	public String toString() {
		return "NodeResumeState[p=\"%s\", o = %s]".formatted(getName(), this.serializedNodeOutput);
	}

}
