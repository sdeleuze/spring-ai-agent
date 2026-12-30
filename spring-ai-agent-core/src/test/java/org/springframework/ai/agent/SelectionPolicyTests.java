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

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.SelectionPolicy.BranchState;
import org.springframework.ai.agent.SelectionPolicy.Selection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Tests for {@link SelectionPolicy}.
 *
 * @author Sebastien Deleuze
 */
class SelectionPolicyTests {

	private static final IllegalStateException FAILURE = new IllegalStateException("failure");

	@Test
	void allWaitsForEveryBranch() {
		SelectionPolicy<String> policy = SelectionPolicy.all();

		assertThat(policy.getTimeout()).isNull();
		assertThat(policy.select(List.of(succeeded("a", 0), pending("b")), false)).isEqualTo(Selection.waiting());
		assertThat(policy.select(List.of(succeeded("a", 1), succeeded("b", 0)), false)).isEqualTo(Selection.of(0, 1));
		assertThat(policy.select(List.of(), false)).isEqualTo(Selection.of(List.of()));
	}

	@Test
	void allFailsWithTheFailureOfABranch() {
		assertThat(SelectionPolicy.<String>all().select(List.of(pending("a"), failed("b", 0)), false))
			.isEqualTo(Selection.failed(FAILURE));
	}

	@Test
	void firstSelectsTheFirstBranchesToSucceed() {
		SelectionPolicy<String> policy = SelectionPolicy.first(2);

		assertThat(policy.select(List.of(pending("a"), succeeded("b", 0), pending("c")), false))
			.isEqualTo(Selection.waiting());
		assertThat(policy.select(List.of(succeeded("a", 2), succeeded("b", 0), succeeded("c", 1)), false))
			.isEqualTo(Selection.of(1, 2));
		assertThat(SelectionPolicy.<String>first().select(List.of(pending("a"), succeeded("b", 0)), false))
			.isEqualTo(Selection.of(1));
	}

	@Test
	void firstIgnoresFailuresAsLongAsEnoughBranchesMaySucceed() {
		SelectionPolicy<String> policy = SelectionPolicy.first(2);

		assertThat(policy.select(List.of(failed("a", 0), succeeded("b", 1), pending("c")), false))
			.isEqualTo(Selection.waiting());
		assertThat(policy.select(List.of(failed("a", 0), succeeded("b", 1), failed("c", 2)), false))
			.isEqualTo(Selection.unsatisfiable("1 of the 3 branches succeeded, 2 required"));
		assertThat(policy.select(List.of(failed("a", 0), pending("b"), pending("c")), true))
			.isEqualTo(Selection.unsatisfiable("0 of the 3 branches succeeded, 2 required"));
	}

	@Test
	void firstMatchingIgnoresTheOutputsNotMatching() {
		SelectionPolicy<String> policy = SelectionPolicy.firstMatching(output -> output.startsWith("valid"));

		assertThat(policy.select(List.of(succeeded("a", 0), pending("b")), false)).isEqualTo(Selection.waiting());
		assertThat(policy.select(List.of(succeeded("a", 0), succeeded("b", 1)), false))
			.isEqualTo(Selection.unsatisfiable("0 of the 2 branches succeeded with a matching output, 1 required"));
		assertThat(policy.select(List.of(succeeded("a", 0), new BranchState<>("b", 1, "valid b", null)), false))
			.isEqualTo(Selection.of(1));
	}

	@Test
	void atLeastSelectsTheBranchesThatSucceededOnceTheyAllCompletedOrTheTimeoutElapsed() {
		SelectionPolicy<String> policy = SelectionPolicy.atLeast(2, Duration.ofSeconds(1));

		assertThat(policy.getTimeout()).isEqualTo(Duration.ofSeconds(1));
		assertThat(policy.select(List.of(succeeded("a", 0), succeeded("b", 1), pending("c")), false))
			.isEqualTo(Selection.waiting());
		assertThat(policy.select(List.of(succeeded("a", 0), succeeded("b", 1), pending("c")), true))
			.isEqualTo(Selection.of(0, 1));
		assertThat(policy.select(List.of(succeeded("a", 0), failed("b", 1), succeeded("c", 2)), false))
			.isEqualTo(Selection.of(0, 2));
	}

	@Test
	void atLeastFailsAsSoonAsTooFewBranchesMaySucceed() {
		SelectionPolicy<String> policy = SelectionPolicy.atLeast(2, Duration.ofSeconds(1));

		assertThat(policy.select(List.of(failed("a", 0), failed("b", 1), pending("c")), false))
			.isEqualTo(Selection.unsatisfiable("0 of the 3 branches succeeded, 2 required"));
		assertThat(policy.select(List.of(succeeded("a", 0), pending("b"), pending("c")), true))
			.isEqualTo(Selection.unsatisfiable("1 of the 3 branches succeeded, 2 required"));
		assertThat(SelectionPolicy.<String>succeededWithin(Duration.ofSeconds(1))
			.select(List.of(failed("a", 0), succeeded("b", 1)), false)).isEqualTo(Selection.of(1));
	}

	@Test
	void atLeastWithoutTimeoutWaitsForEveryBranch() {
		SelectionPolicy<String> policy = SelectionPolicy.atLeast(1);

		assertThat(policy.getTimeout()).isNull();
		assertThat(policy.select(List.of(succeeded("a", 0), pending("b")), false)).isEqualTo(Selection.waiting());
		assertThat(policy.select(List.of(succeeded("a", 0), failed("b", 1)), false)).isEqualTo(Selection.of(0));
	}

	@Test
	void withTimeoutDecidesLikeThePolicy() {
		SelectionPolicy<String> policy = SelectionPolicy.<String>first().withTimeout(Duration.ofSeconds(1));

		assertThat(policy.getTimeout()).isEqualTo(Duration.ofSeconds(1));
		assertThat(policy.select(List.of(pending("a"), succeeded("b", 0)), false)).isEqualTo(Selection.of(1));
		assertThat(policy.select(List.of(pending("a"), pending("b")), true))
			.isEqualTo(Selection.unsatisfiable("0 of the 2 branches succeeded, 1 required"));
		assertThat(policy.withTimeout(Duration.ofSeconds(2)).getTimeout()).isEqualTo(Duration.ofSeconds(2));
	}

	@Test
	void argumentsAreValidated() {
		assertThatIllegalArgumentException().isThrownBy(() -> SelectionPolicy.first(0))
			.withMessage("n must be positive, but is 0");
		assertThatIllegalArgumentException().isThrownBy(() -> SelectionPolicy.atLeast(0, Duration.ZERO))
			.withMessage("n must be positive, but is 0");
		assertThatIllegalArgumentException().isThrownBy(() -> SelectionPolicy.atLeast(0))
			.withMessage("n must be positive, but is 0");
		assertThatIllegalArgumentException().isThrownBy(() -> SelectionPolicy.all().withTimeout(Duration.ofSeconds(-1)))
			.withMessage("timeout must not be negative, but is PT-1S");
		assertThatIllegalArgumentException().isThrownBy(() -> SelectionPolicy.succeededWithin(Duration.ofSeconds(-1)))
			.withMessage("timeout must not be negative, but is PT-1S");
	}

	@Test
	void branchStateAccessorsRequireTheMatchingOutcome() {
		assertThat(pending("a").completed()).isFalse();
		assertThat(succeeded("a", 0).output()).isEqualTo("a");
		assertThat(failed("a", 0).failure()).isSameAs(FAILURE);
		assertThatIllegalStateException().isThrownBy(() -> pending("a").output())
			.withMessage("Branch 'a' did not succeed, so has no output");
		assertThatIllegalStateException().isThrownBy(() -> failed("a", 0).output())
			.withMessage("Branch 'a' did not succeed, so has no output");
		assertThatIllegalStateException().isThrownBy(() -> new BranchState<>("a", 0, null, null).output())
			.withMessage("Branch 'a' returned null, so has no output");
		assertThatIllegalStateException().isThrownBy(() -> succeeded("a", 0).failure())
			.withMessage("Branch 'a' did not fail, so has no failure");
	}

	@Test
	void branchStateIsValidated() {
		assertThatIllegalArgumentException().isThrownBy(() -> new BranchState<>("a", -1, "a", null))
			.withMessage("Branch 'a' is not completed, so has no output or failure");
		assertThatIllegalArgumentException().isThrownBy(() -> new BranchState<>("a", -1, null, FAILURE))
			.withMessage("Branch 'a' is not completed, so has no output or failure");
		assertThatIllegalArgumentException().isThrownBy(() -> new BranchState<>("a", 0, "a", FAILURE))
			.withMessage("Branch 'a' cannot have both an output and a failure");
	}

	private static BranchState<String> pending(String name) {
		return BranchState.pending(name);
	}

	private static BranchState<String> succeeded(String name, int completionOrder) {
		return new BranchState<>(name, completionOrder, name, null);
	}

	private static BranchState<String> failed(String name, int completionOrder) {
		return new BranchState<>(name, completionOrder, null, FAILURE);
	}

}
