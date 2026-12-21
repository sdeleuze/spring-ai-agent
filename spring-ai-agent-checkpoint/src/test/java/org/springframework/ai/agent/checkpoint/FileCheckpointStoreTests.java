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

package org.springframework.ai.agent.checkpoint;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.StringNode;

import org.springframework.ai.agent.ParentResumeState;
import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.chat.metadata.DefaultUsage;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author Sebastien Deleuze
 */
class FileCheckpointStoreTests {

	@Test
	void returnsTheLatestSnapshot(@TempDir Path dir) {
		FileCheckpointStore checkpointStore = new FileCheckpointStore(dir.toFile());
		RunIdentification runId = RunIdentification.random();

		checkpointStore.save(runId, snapshot("first"));
		checkpointStore.save(runId, snapshot("second"));

		assertThat(checkpointStore.getLatestSnapshot(runId)).isInstanceOfSatisfying(ParentResumeState.class,
				state -> assertThat(state.getChildName()).isEqualTo("second"));
	}

	@Test
	void restoresEachNestingLevel(@TempDir Path dir) {
		FileCheckpointStore checkpointStore = new FileCheckpointStore(dir.toFile());
		RunIdentification runId = RunIdentification.random();
		ResumeState innermost = new ResumeState(List.of(), Map.of("key", StringNode.valueOf("value")),
				new DefaultUsage(1, 2), StringNode.valueOf("input"));

		checkpointStore.save(runId,
				new ParentResumeState(List.of(), Map.of(), new DefaultUsage(3, 4), NullNode.instance, "agent",
						new ParentResumeState(List.of(), Map.of(), null, NullNode.instance, "subgraph", innermost)));

		assertThat(checkpointStore.getLatestSnapshot(runId)).usingRecursiveComparison()
			.isEqualTo(new ParentResumeState(List.of(), Map.of(), new DefaultUsage(3, 4), NullNode.instance, "agent",
					new ParentResumeState(List.of(), Map.of(), null, NullNode.instance, "subgraph", innermost)));
	}

	@Test
	void lookupDoesNotCreateAFile(@TempDir Path dir) throws IOException {
		FileCheckpointStore checkpointStore = new FileCheckpointStore(dir.toFile());

		assertThat(checkpointStore.getLatestSnapshot(RunIdentification.random())).isNull();
		assertThat(filesIn(dir)).isEmpty();
	}

	@Test
	void idsDoNotSelectAPathOutsideOfTheDirectory(@TempDir Path dir) throws IOException {
		Path checkpoints = Files.createDirectory(dir.resolve("checkpoints"));
		FileCheckpointStore checkpointStore = new FileCheckpointStore(checkpoints.toFile());
		RunIdentification runId = new RunIdentification("../../escaped", "../escaped");

		checkpointStore.save(runId, snapshot("step"));

		assertThat(filesIn(dir)).containsExactly(checkpoints);
		assertThat(filesIn(checkpoints)).singleElement()
			.satisfies(file -> assertThat(file.getFileName().toString()).matches("[0-9a-f]{64}-[0-9a-f]{64}\\.json"));
		assertThat(checkpointStore.getLatestSnapshot(runId)).isInstanceOfSatisfying(ParentResumeState.class,
				state -> assertThat(state.getChildName()).isEqualTo("step"));
	}

	@Test
	void runsDoNotShareAFile(@TempDir Path dir) {
		FileCheckpointStore checkpointStore = new FileCheckpointStore(dir.toFile());

		checkpointStore.save(new RunIdentification("a-b", "c"), snapshot("first"));

		assertThat(checkpointStore.getLatestSnapshot(new RunIdentification("a", "b-c"))).isNull();
	}

	@Test
	void leavesNoTemporaryFile(@TempDir Path dir) throws IOException {
		FileCheckpointStore checkpointStore = new FileCheckpointStore(dir.toFile());
		RunIdentification runId = RunIdentification.random();

		checkpointStore.save(runId, snapshot("first"));
		checkpointStore.save(runId, snapshot("second"));

		assertThat(filesIn(dir)).singleElement()
			.satisfies(file -> assertThat(file.getFileName().toString()).endsWith(".json"));
	}

	@Test
	void deletesTheSnapshotOfARun(@TempDir Path dir) throws IOException {
		FileCheckpointStore checkpointStore = new FileCheckpointStore(dir.toFile());
		RunIdentification runId = RunIdentification.random();
		RunIdentification otherRunId = RunIdentification.random();
		checkpointStore.save(runId, snapshot("first"));
		checkpointStore.save(otherRunId, snapshot("other"));

		checkpointStore.delete(runId);
		checkpointStore.delete(RunIdentification.random());

		assertThat(checkpointStore.getLatestSnapshot(runId)).isNull();
		assertThat(checkpointStore.getLatestSnapshot(otherRunId)).isInstanceOfSatisfying(ParentResumeState.class,
				state -> assertThat(state.getChildName()).isEqualTo("other"));
		assertThat(filesIn(dir)).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0.123456789012345678", "19.90", "19.9", "100.0", "1E+3", "1E+400" })
	void keepsBigDecimalValues(String number, @TempDir Path dir) {
		BigDecimal value = new BigDecimal(number);

		assertThat(saveAndRestore(value, BigDecimal.class, dir)).isEqualTo(value);
	}

	@ParameterizedTest
	@ValueSource(doubles = { 0.1, 19.9, 100.0, 1.0E10, 1.0E-5, Double.MAX_VALUE, Double.MIN_VALUE })
	void keepsDoubleValuesWithoutADeclaredType(double value, @TempDir Path dir) {
		assertThat(saveAndRestore(value, Object.class, dir)).isEqualTo(value);
	}

	private static <T> T saveAndRestore(Object value, Class<T> type, Path dir) {
		FileCheckpointStore checkpointStore = new FileCheckpointStore(dir.toFile());
		RunIdentification runId = RunIdentification.random();
		JsonMapper jsonMapper = JsonMapper.shared();
		checkpointStore.save(runId, new ResumeState(List.of(), Map.of(), null, jsonMapper.valueToTree(value)));
		ResumeState restored = checkpointStore.getLatestSnapshot(runId);
		assertThat(restored).isNotNull();
		return jsonMapper.treeToValue(restored.getSerializedInputValue(), type);
	}

	private static ResumeState snapshot(String name) {
		return new ParentResumeState(List.of(), Map.of(), null, NullNode.instance, name,
				new ResumeState(List.of(), Map.of(), null, NullNode.instance));
	}

	private static List<Path> filesIn(Path dir) throws IOException {
		try (Stream<Path> files = Files.list(dir)) {
			return files.toList();
		}
	}

}
