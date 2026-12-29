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

package org.springframework.ai.agent.a2a.server;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Part;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.ResumeState;
import org.springframework.core.ParameterizedTypeReference;

/**
 * An {@link Agent} that exposes an agent working with domain types as an A2A agent: the
 * parts of the incoming message are converted to the input of the delegate, and its
 * output is converted to artifacts.
 * <p>
 * Conversions are done with the {@link ConvertingAgentBuilder#inputConverter(BiFunction)
 * input converter} and the {@link ConvertingAgentBuilder#outputConverter(BiFunction)
 * output converter} of the builder, and for an interruption of the delegate with its
 * {@link ConvertingAgentBuilder#interruptionPayloadConverter(BiFunction) interruption
 * payload converter} and {@link ConvertingAgentBuilder#resumeValueConverter(BiFunction)
 * resume value converter}, which have simple defaults.
 * <p>
 * The delegate runs as a subagent, so run-level features, like a {@code SessionFeature}
 * making it resumable with checkpointing enabled, are enabled on this agent.
 *
 * @param <I> the input type of the delegate
 * @param <O> the output type of the delegate
 * @author Eric Bottard
 * @author Ilayaperumal Gopinathan
 * @see #builder(Agent)
 */
public class ConvertingAgent<I, O> extends AbstractAgent<List<Part<?>>, List<Artifact>> {

	private static final String DELEGATE = "delegate";

	private static final ParameterizedTypeReference<List<Part<?>>> PARTS_TYPE_REF = new ParameterizedTypeReference<>() {
	};

	private static final ParameterizedTypeReference<List<Artifact>> ARTIFACTS_TYPE_REF = new ParameterizedTypeReference<>() {
	};

	private final Agent<I, O> delegate;

	private final BiFunction<List<Part<?>>, ExecutionContext, I> inputConverter;

	private final BiFunction<O, ExecutionContext, List<Artifact>> outputConverter;

	private final BiFunction<List<Part<?>>, ExecutionContext, Object> resumeValueConverter;

	private final BiFunction<Object, ExecutionContext, List<Part<?>>> interruptionPayloadConverter;

	ConvertingAgent(ConvertingAgentBuilder<I, O> builder) {
		super(builder, PARTS_TYPE_REF, ARTIFACTS_TYPE_REF);
		this.delegate = builder.delegate;
		this.inputConverter = builder.inputConverter();
		this.outputConverter = builder.outputConverter();
		this.resumeValueConverter = builder.resumeValueConverter();
		this.interruptionPayloadConverter = builder.interruptionPayloadConverter();
	}

	/**
	 * Create a builder for an agent exposing the given delegate.
	 */
	public static <I1, O1> ConvertingAgentBuilder<I1, O1> builder(Agent<I1, O1> delegate) {
		return new ConvertingAgentBuilder<>(delegate);
	}

	@Override
	protected List<Artifact> execute(List<Part<?>> input, ExecutionContext context) {
		I in = this.inputConverter.apply(input, context);
		return invokeDelegate(() -> this.delegate.nestedResult(in, context, DELEGATE).output(), context);
	}

	@Override
	protected List<Artifact> resume(ExecutionContext context) {
		context.restoreResumeState(ResumeState.class);
		List<Part<?>> answer = context.consumeResumeValue(PARTS_TYPE_REF);
		Object value = (answer != null ? this.resumeValueConverter.apply(answer, context) : null);
		return invokeDelegate(() -> this.delegate.resumeNestedResult(context, DELEGATE, value).output(), context);
	}

	private List<Artifact> invokeDelegate(Supplier<O> invocation, ExecutionContext context) {
		O output;
		try {
			output = invocation.get();
		}
		catch (InteractionRequiredException ex) {
			InteractionRequiredException converted = new InteractionRequiredException(
					this.interruptionPayloadConverter.apply(ex.getPayload(), context), ex.getRunId(), ex.getPath());
			converted.initCause(ex);
			throw converted;
		}
		return this.outputConverter.apply(output, context);
	}

}
