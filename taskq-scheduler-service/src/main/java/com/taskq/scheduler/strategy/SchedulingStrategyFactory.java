package com.taskq.scheduler.strategy;

import com.taskq.common.enums.SchedulingStrategyType;
import com.taskq.scheduler.config.SchedulerProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Factory pattern: resolves the correct {@link SchedulingStrategy} bean for a job without
 * {@code SchedulerEngine} knowing any concrete strategy type. Spring collects every
 * {@code SchedulingStrategy} bean into {@code strategies}; adding a 5th algorithm later is a
 * single new {@code @Component} class, zero changes here. See docs/06-scheduling-algorithms.md.
 */
@Component
public class SchedulingStrategyFactory {

    private final Map<SchedulingStrategyType, SchedulingStrategy> strategies;
    private final SchedulingStrategyType defaultStrategy;

    public SchedulingStrategyFactory(List<SchedulingStrategy> strategyBeans, SchedulerProperties properties) {
        this.strategies = strategyBeans.stream()
                .collect(Collectors.toMap(SchedulingStrategy::type, Function.identity()));
        this.defaultStrategy = properties.defaultStrategy() != null ? properties.defaultStrategy() : SchedulingStrategyType.LEAST_LOADED;
    }

    public SchedulingStrategy resolve(SchedulingStrategyType requested) {
        SchedulingStrategyType type = requested != null ? requested : defaultStrategy;
        SchedulingStrategy strategy = strategies.get(type);
        if (strategy == null) {
            throw new IllegalStateException("No SchedulingStrategy registered for type " + type);
        }
        return strategy;
    }
}
