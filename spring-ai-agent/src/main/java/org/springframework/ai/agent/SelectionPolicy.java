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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

import org.springframework.util.Assert;

/**
 * Decides which parallel branch results to return and when to stop waiting, used by
 * {@link ParallelExecution}, typically for the parallel nodes of a graph.
 *
 * <p>
 * Built-in policies select:
 * <ul>
 * <li>{@link #all() all the branches}, once they all succeeded,</li>
 * <li>{@link #first(int) the first branches to succeed},</li>
 * <li>{@link #firstMatching(int, Predicate) the first branches to succeed with a matching
 * output},</li>
 * <li>{@link #atLeast(int) the branches that succeeded}, once they all completed, at
 * least a given number of them.</li>
 * </ul>
 * Any policy can be given a timeout with {@link #withTimeout(Duration)}. Once a decision
 * is made, remaining branches are cancelled. The outputs are returned in declaration
 * order, {@code null} for the branches not selected, after all branches end.
 *
 * @param <T> the output type of the branches
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @see ParallelExecution
 */
@FunctionalInterface
public interface SelectionPolicy<T> {

	/**
	 * Return the maximum time to wait from the start of the branches, after which the
	 * policy is consulted a last time, with branches not completed, or {@code null}, the
	 * default, to wait without limit, see {@link #withTimeout(Duration)}. Branch
	 * completions recorded after the timeout are ignored. Since the execution returns
	 * only once the cancelled branches end, it may return later than the timeout.
	 */
	default @Nullable Duration getTimeout() {
		return null;
	}

	/**
	 * Decide, given the state of every branch. Called on the execution's calling thread
	 * before branches start, after each completion, and when the timeout elapses, until a
	 * decision is made. Branch states remain stable during the call. Implementations
	 * should be quick and derive decisions from the supplied states, since a policy may
	 * be shared by concurrent executions.
	 * @param branches the state of the branches, in declaration order, to read during the
	 * call only, since it changes as branches complete
	 * @param timedOut whether the {@link #getTimeout() timeout} elapsed, in which case
	 * returning {@link Selection#waiting()} declares the policy
	 * {@link Selection#unsatisfiable(String) unsatisfiable}
	 * @return the decision
	 */
	Selection select(List<BranchState<T>> branches, boolean timedOut);

	/**
	 * Return a policy deciding like this one, but waiting no longer than the given
	 * timeout, like
	 * {@code SelectionPolicy.<Answer>first().withTimeout(Duration.ofSeconds(30))}: the
	 * execution fails if the policy keeps waiting once the timeout elapsed.
	 * @param timeout the maximum time to wait, replacing the one of this policy, if any
	 * @throws IllegalArgumentException if the timeout is negative
	 * @see #getTimeout()
	 */
	default SelectionPolicy<T> withTimeout(Duration timeout) {
		Assert.isTrue(!timeout.isNegative(), () -> "timeout must not be negative, but is " + timeout);
		SelectionPolicy<T> policy = this;
		return new SelectionPolicy<>() {

			@Override
			public Duration getTimeout() {
				return timeout;
			}

			@Override
			public Selection select(List<BranchState<T>> branches, boolean timedOut) {
				return policy.select(branches, timedOut);
			}

		};
	}

	/**
	 * Select all the branches once they all succeeded. The first failure is thrown as is,
	 * the other branches being cancelled.
	 */
	static <T> SelectionPolicy<T> all() {
		return (branches, timedOut) -> {
			int succeeded = 0;
			// Consulted on each completion, so a failure is the first one
			for (BranchState<T> branch : branches) {
				if (branch.failed()) {
					return Selection.failed(branch.failure());
				}
				if (branch.succeeded()) {
					succeeded++;
				}
			}
			if (succeeded == branches.size()) {
				return Selection.of(IntStream.range(0, branches.size()).boxed().toList());
			}
			return Selection.waiting();
		};
	}

	/**
	 * Select the first branch to succeed, ignoring failures as long as another branch may
	 * succeed.
	 * @see #first(int)
	 */
	static <T> SelectionPolicy<T> first() {
		return first(1);
	}

	/**
	 * Select the first {@code n} branches to succeed, ignoring failures as long as enough
	 * other branches may succeed.
	 * @param n the number of branches to select
	 * @throws IllegalArgumentException if {@code n} is not positive
	 */
	static <T> SelectionPolicy<T> first(int n) {
		return firstMatching(n, output -> true, "succeeded");
	}

	/**
	 * Select the first branch to succeed with an output matching the given predicate,
	 * like a valid answer.
	 * @param predicate the predicate the output of the selected branch matches
	 * @see #firstMatching(int, Predicate)
	 */
	static <T> SelectionPolicy<T> firstMatching(Predicate<? super T> predicate) {
		return firstMatching(1, predicate);
	}

	/**
	 * Select the first {@code n} branches to succeed with an output matching the given
	 * predicate, ignoring failures and outputs not matching as long as enough other
	 * branches may match.
	 * @param n the number of branches to select
	 * @param predicate the predicate the outputs of the selected branches match
	 * @throws IllegalArgumentException if {@code n} is not positive
	 */
	static <T> SelectionPolicy<T> firstMatching(int n, Predicate<? super T> predicate) {
		return firstMatching(n, predicate, "succeeded with a matching output");
	}

	private static <T> SelectionPolicy<T> firstMatching(int n, Predicate<? super T> predicate, String outcome) {
		Assert.isTrue(n > 0, () -> "n must be positive, but is " + n);
		return (branches, timedOut) -> {
			List<Integer> matching = new ArrayList<>();
			int pending = 0;
			for (int i = 0; i < branches.size(); i++) {
				BranchState<T> branch = branches.get(i);
				if (!branch.completed()) {
					pending++;
				}
				else if (branch.succeeded() && predicate.test(branch.output())) {
					matching.add(i);
				}
			}
			if (matching.size() >= n) {
				matching.sort(Comparator.comparingInt(i -> branches.get(i).completionOrder()));
				return Selection.of(matching.subList(0, n));
			}
			if (timedOut || matching.size() + pending < n) {
				return Selection.unsatisfiable("%d of the %d branches %s, %d required".formatted(matching.size(),
						branches.size(), outcome, n));
			}
			return Selection.waiting();
		};
	}

	/**
	 * Wait for every branch, but no longer than the given timeout, then select the
	 * branches that succeeded, at least one.
	 * @param timeout the maximum time to wait
	 * @throws IllegalArgumentException if the timeout is negative
	 * @see #atLeast(int, Duration)
	 */
	static <T> SelectionPolicy<T> succeededWithin(Duration timeout) {
		return atLeast(1, timeout);
	}

	/**
	 * Wait for every branch, then select the branches that succeeded, at least {@code n},
	 * like a quorum.
	 * @param n the minimum number of branches to select
	 * @throws IllegalArgumentException if {@code n} is not positive
	 */
	static <T> SelectionPolicy<T> atLeast(int n) {
		Assert.isTrue(n > 0, () -> "n must be positive, but is " + n);
		return (branches, timedOut) -> {
			List<Integer> succeeded = new ArrayList<>();
			int pending = 0;
			for (int i = 0; i < branches.size(); i++) {
				BranchState<T> branch = branches.get(i);
				if (branch.succeeded()) {
					succeeded.add(i);
				}
				else if (!branch.completed()) {
					pending++;
				}
			}
			boolean done = (timedOut || pending == 0);
			if (succeeded.size() + (done ? 0 : pending) < n) {
				return Selection.unsatisfiable(
						"%d of the %d branches succeeded, %d required".formatted(succeeded.size(), branches.size(), n));
			}
			return (done ? Selection.of(succeeded) : Selection.waiting());
		};
	}

	/**
	 * Variant of {@link #atLeast(int)} waiting no longer than the given timeout, then
	 * selecting the branches that succeeded within it.
	 * @param n the minimum number of branches to select
	 * @param timeout the maximum time to wait
	 * @throws IllegalArgumentException if {@code n} is not positive, or the timeout is
	 * negative
	 * @see #withTimeout(Duration)
	 */
	static <T> SelectionPolicy<T> atLeast(int n, Duration timeout) {
		return SelectionPolicy.<T>atLeast(n).withTimeout(timeout);
	}

	/**
	 * The state of a branch, as seen by a policy.
	 *
	 * @param name the name of the branch
	 * @param completionOrder the rank of the branch in the completion order, from 0, or
	 * -1 while it is not completed
	 * @param output the output of the branch, if it succeeded
	 * @param failure the exception thrown by the branch, if it failed
	 * @param <T> the output type of the branch
	 */
	record BranchState<T>(String name, int completionOrder, @Nullable T output, @Nullable Throwable failure) {

		/**
		 * @throws IllegalArgumentException if the branch is not completed but has an
		 * output or a failure, or has both
		 */
		public BranchState {
			Assert.isTrue(completionOrder >= 0 || (output == null && failure == null),
					() -> "Branch '" + name + "' is not completed, so has no output or failure");
			Assert.isTrue(output == null || failure == null,
					() -> "Branch '" + name + "' cannot have both an output and a failure");
		}

		/**
		 * Create the state of a branch not completed yet.
		 */
		public static <T> BranchState<T> pending(String name) {
			return new BranchState<>(name, -1, null, null);
		}

		/**
		 * Return whether the branch completed, successfully or not.
		 */
		public boolean completed() {
			return this.completionOrder >= 0;
		}

		/**
		 * Return whether the branch completed with an {@link #output() output}.
		 */
		public boolean succeeded() {
			return completed() && this.failure == null;
		}

		/**
		 * Return whether the branch completed with a {@link #failure() failure}.
		 */
		public boolean failed() {
			return this.failure != null;
		}

		/**
		 * Return the output of the branch, which succeeded.
		 * @throws IllegalStateException if the branch did not succeed, or returned
		 * {@code null}
		 */
		@Override
		public T output() {
			if (!succeeded() || this.output == null) {
				throw new IllegalStateException("Branch '" + this.name + "' "
						+ (succeeded() ? "returned null" : "did not succeed") + ", so has no output");
			}
			return this.output;
		}

		/**
		 * Return the exception thrown by the branch, which failed.
		 * @throws IllegalStateException if the branch did not fail
		 */
		@Override
		public Throwable failure() {
			if (this.failure == null) {
				throw new IllegalStateException("Branch '" + this.name + "' did not fail, so has no failure");
			}
			return this.failure;
		}

	}

	/**
	 * The decision of a policy.
	 */
	sealed interface Selection {

		/**
		 * Keep waiting for branches to complete.
		 */
		static Selection waiting() {
			return Waiting.INSTANCE;
		}

		/**
		 * Select the branches at the given indices, in any order, which succeeded.
		 */
		static Selection of(int... indices) {
			return new Selected(Arrays.stream(indices).boxed().toList());
		}

		/**
		 * Select the branches at the given indices, in any order, which succeeded.
		 */
		static Selection of(List<Integer> indices) {
			return new Selected(indices);
		}

		/**
		 * Declare that the policy cannot be satisfied: the execution throws an
		 * {@link IllegalStateException} with the given reason, the first failure of the
		 * branches as cause, and their other failures suppressed.
		 */
		static Selection unsatisfiable(String reason) {
			return new Unsatisfiable(reason);
		}

		/**
		 * Fail the execution with the given exception, thrown as is, or wrapped in an
		 * {@link IllegalStateException} if checked.
		 */
		static Selection failed(Throwable failure) {
			return new Failed(failure);
		}

		/**
		 * See {@link Selection#waiting()}.
		 */
		record Waiting() implements Selection {

			private static final Waiting INSTANCE = new Waiting();

		}

		/**
		 * See {@link Selection#of(List)}.
		 *
		 * @param indices the indices of the selected branches
		 */
		record Selected(List<Integer> indices) implements Selection {

			public Selected {
				indices = List.copyOf(indices);
			}

		}

		/**
		 * See {@link Selection#unsatisfiable(String)}.
		 *
		 * @param reason why the policy cannot be satisfied
		 */
		record Unsatisfiable(String reason) implements Selection {
		}

		/**
		 * See {@link Selection#failed(Throwable)}.
		 *
		 * @param failure the exception to throw
		 */
		record Failed(Throwable failure) implements Selection {
		}

	}

}
