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

package org.springframework.ai.agent;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.util.Assert;

/**
 * The {@link ResumeState} of a level that was running a subagent or a subgraph, whose
 * state is the {@link #getChild() child}.
 * <p>
 * The {@link #getChildName() child name} is the one of the nested context of the child,
 * so the chain of child names plays the role of the {@link ExecutionContext#getPath()
 * path} of the point to resume from.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public class ParentResumeState extends ResumeState {

	private final String childName;

	private final ResumeState child;

	/**
	 * Create the resume state of a level running a subagent or a subgraph.
	 * @param serializedConversation the serialized conversation of the context of this
	 * level, or {@code null} if it is held elsewhere, see
	 * {@link #getSerializedConversation()}
	 * @param serializedStorage the serialized storage of the context of this level
	 * @param usage the {@link ExecutionContext#getUsage() usage} of the context of this
	 * level, if any
	 * @param serializedInputValue the serialized input of the context of this level, a
	 * JSON {@code null} if it has none, see {@link #getSerializedInputValue()}
	 * @param childName the name of the nested context of the child
	 * @param child the resume state of the next nesting level
	 */
	@JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
	public ParentResumeState(@JsonProperty("serializedConversation") @Nullable List<JsonNode> serializedConversation,
			@JsonProperty("serializedStorage") Map<String, JsonNode> serializedStorage,
			@JsonProperty("usage") @JsonDeserialize(as = DefaultUsage.class) @Nullable Usage usage,
			@JsonProperty("serializedInputValue") JsonNode serializedInputValue,
			@JsonProperty("childName") String childName, @JsonProperty("child") ResumeState child) {
		super(serializedConversation, serializedStorage, usage, serializedInputValue);
		Assert.notNull(childName, "childName must not be null");
		Assert.notNull(child, "child must not be null");
		this.childName = childName;
		this.child = child;
	}

	/**
	 * Return the non-hierarchical name of the nested context of the {@link #getChild()
	 * child}, like the name of the graph node running a subagent or a subgraph.
	 */
	public String getChildName() {
		return this.childName;
	}

	/**
	 * Return the resume state of the next nesting level, the one of the subagent or
	 * subgraph run by this level.
	 */
	public ResumeState getChild() {
		return this.child;
	}

}
