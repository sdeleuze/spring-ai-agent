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

package org.springframework.ai.agent.session;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AutoClose;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.StringNode;

import org.springframework.ai.agent.ParentResumeState;
import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.SessionService;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
@ParameterizedClass
@ValueSource(strings = { "memory", "jdbc" })
class CheckpointEventsTests {

	private static final RunIdentification RUN = new RunIdentification("session", "run");

	@AutoClose
	private final TestSessionStore store;

	private final SessionService sessions;

	CheckpointEventsTests(String kind) {
		this.store = new TestSessionStore(kind);
		this.sessions = this.store.sessions;
		this.sessions.create(CreateSessionRequest.builder().id("session").build());
	}

	@Test
	void newestCheckpointOfTheSessionDecides() {
		assertThat(findChildName(RUN)).isNull();

		save(RUN, state("first"));
		save(RUN, state("second"));
		assertThat(findChildName(RUN)).isEqualTo("second");
		RunIdentification otherRun = new RunIdentification("session", "other");
		assertThat(findChildName(otherRun)).isNull();

		save(otherRun, state("third"));
		assertThat(findChildName(RUN)).isNull();
		assertThat(findChildName(otherRun)).isEqualTo("third");

		this.sessions.appendEvent(CheckpointEvents.completion(otherRun));
		assertThat(findChildName(otherRun)).isNull();
	}

	@Test
	void restoresEachNestingLevel() {
		ResumeState innermost = new ResumeState(null, Map.of("key", StringNode.valueOf("value")),
				new DefaultUsage(1, 2), StringNode.valueOf("input"));
		ResumeState state = new ParentResumeState(null, Map.of(), new DefaultUsage(3, 4), NullNode.instance, "agent",
				new ParentResumeState(List.of(StringNode.valueOf("message")), Map.of(), null, NullNode.instance,
						"subgraph", innermost));

		save(RUN, state);

		assertThat(CheckpointEvents.findState(this.sessions, RUN)).usingRecursiveComparison().isEqualTo(state);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0.123456789012345678", "19.90", "19.9", "100.0", "1E+3", "1E+400" })
	void keepsBigDecimalValues(String number) {
		BigDecimal value = new BigDecimal(number);

		assertThat(saveAndRestore(value, BigDecimal.class)).isEqualTo(value);
	}

	@ParameterizedTest
	@ValueSource(doubles = { 0.1, 19.9, 100.0, 1.0E10, 1.0E-5, Double.MAX_VALUE, Double.MIN_VALUE })
	void keepsDoubleValuesWithoutADeclaredType(double value) {
		assertThat(saveAndRestore(value, Object.class)).isEqualTo(value);
	}

	private <T> T saveAndRestore(Object value, Class<T> type) {
		JsonMapper jsonMapper = JsonMapper.shared();
		save(RUN, new ResumeState(null, Map.of(), null, jsonMapper.valueToTree(value)));
		ResumeState restored = CheckpointEvents.findState(this.sessions, RUN);
		assertThat(restored).isNotNull();
		return jsonMapper.treeToValue(restored.getSerializedInputValue(), type);
	}

	private void save(RunIdentification runId, ResumeState state) {
		this.sessions.appendEvent(CheckpointEvents.create(runId, state));
	}

	private String findChildName(RunIdentification runId) {
		ResumeState state = CheckpointEvents.findState(this.sessions, runId);
		return (state != null) ? ((ParentResumeState) state).getChildName() : null;
	}

	private static ResumeState state(String childName) {
		return new ParentResumeState(null, Map.of(), null, NullNode.instance, childName,
				new ResumeState(null, Map.of(), null, NullNode.instance));
	}

}
