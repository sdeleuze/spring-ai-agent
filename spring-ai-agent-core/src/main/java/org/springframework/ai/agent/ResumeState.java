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
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;

/**
 * A serializable data structure that captures the state of an {@link ExecutionContext} so
 * that {@link Agent#result(Object, RunIdentification) running} can resume from some
 * point.
 * <p>
 * A resume state describes one level of nesting: the conversation, storage and
 * {@link #getUsage() usage} of the context at that level. When the turn was checkpointed
 * while that level ran a subagent or a subgraph, it is a {@link ParentResumeState}, which
 * also holds the state of the next nesting level. The conversation and storage of the
 * innermost level are enough for its agent to resume its turn, see {@link TurnHook}, like
 * a graph its last completed node.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @see ExecutionContext#restoreResumeState(Class)
 */
@JsonTypeInfo(use = Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({ @Type(value = ResumeState.class, name = "rs"),
		@Type(value = ParentResumeState.class, name = "parent") })
public class ResumeState {

	/**
	 * The serialized {@link ExecutionContext#getConversation() conversation}.
	 */
	private final @Nullable List<JsonNode> serializedConversation;

	/**
	 * The serialized {@link ExecutionContext#getStorage() storage}.
	 */
	private final Map<String, JsonNode> serializedStorage;

	private final @Nullable Usage usage;

	/**
	 * The serialized {@link ExecutionContext#getInputValue() input} of the context of
	 * this level.
	 */
	private final JsonNode serializedInputValue;

	/**
	 * Create a resume state.
	 * @param serializedConversation the serialized conversation of the context of this
	 * level, or {@code null} if it is held elsewhere, see
	 * {@link #getSerializedConversation()}
	 * @param serializedStorage the serialized storage of the context of this level
	 * @param usage the {@link ExecutionContext#getUsage() usage} of the context of this
	 * level, if any
	 * @param serializedInputValue the serialized input of the context of this level, a
	 * JSON {@code null} if it has none, see {@link #getSerializedInputValue()}
	 */
	@JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
	public ResumeState(@JsonProperty("serializedConversation") @Nullable List<JsonNode> serializedConversation,
			@JsonProperty("serializedStorage") Map<String, JsonNode> serializedStorage,
			@JsonProperty("usage") @JsonDeserialize(as = DefaultUsage.class) @Nullable Usage usage,
			@JsonProperty("serializedInputValue") JsonNode serializedInputValue) {
		this.serializedConversation = serializedConversation;
		this.serializedStorage = serializedStorage;
		this.usage = usage;
		this.serializedInputValue = serializedInputValue;
	}

	/**
	 * Return the serialized {@link ExecutionContext#getConversation() conversation} of
	 * the context of this level, or {@code null} if it is held elsewhere: by the feature
	 * storing this state, like in a session, or by the parent level for a subgraph.
	 * <p>
	 * The conversation of the context is then left as is when resuming, since it is
	 * restored separately, and can have changed since this state was created.
	 */
	public @Nullable List<JsonNode> getSerializedConversation() {
		return this.serializedConversation;
	}

	/**
	 * Return the serialized {@link ExecutionContext#getStorage() storage} of the context
	 * of this level.
	 */
	public Map<String, JsonNode> getSerializedStorage() {
		return this.serializedStorage;
	}

	/**
	 * The {@link ExecutionContext#getUsage() usage} of the context of this level so far,
	 * the one of the run for the root level, or {@code null} for states stored without
	 * it.
	 */
	public @Nullable Usage getUsage() {
		return this.usage;
	}

	/**
	 * The serialized {@link ExecutionContext#getInputValue() input} of the context of
	 * this level, which is the input of the graph node or agent tool of the previous
	 * level that runs it.
	 * <p>
	 * It is a JSON {@code null} for a level which was itself resumed, without input, like
	 * the root one of a resumed run. A level run by a graph node always has one, to
	 * execute this node again when resuming.
	 */
	public JsonNode getSerializedInputValue() {
		return this.serializedInputValue;
	}

}
