package com.gridweaver.statemachine;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.StateMachineEventResult;
import org.springframework.statemachine.support.DefaultStateMachineContext;
import org.springframework.statemachine.config.StateMachineFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Runs battery events through real Spring State Machine instances.
 *
 * <p>One machine per battery would cost tens of KB each (50k batteries = GBs), so a small pool of
 * machines is shared: for every event the machine is rewound to the battery's current state, the
 * event is sent, and the resulting state is read back. The battery's state itself lives in
 * {@code GridNode}; Spring State Machine is the authority on which transitions are legal.
 */
@Component
public class SpringBatteryTransitioner implements BatteryTransitioner {

  private static final int POOL_SIZE = 16;

  private final BlockingQueue<StateMachine<BatteryState, BatteryEvent>> pool =
      new ArrayBlockingQueue<>(POOL_SIZE);

  public SpringBatteryTransitioner(StateMachineFactory<BatteryState, BatteryEvent> factory) {
    for (int i = 0; i < POOL_SIZE; i++) {
      StateMachine<BatteryState, BatteryEvent> sm = factory.getStateMachine();
      sm.startReactively().block();
      pool.add(sm);
    }
  }

  @Override
  public Optional<BatteryState> fire(BatteryState current, BatteryEvent event) {
    StateMachine<BatteryState, BatteryEvent> sm;
    try {
      sm = pool.take();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Optional.empty();
    }
    try {
      sm.getStateMachineAccessor().doWithAllRegions(access ->
          access.resetStateMachineReactively(
              new DefaultStateMachineContext<>(current, null, null, null)).block());

      List<StateMachineEventResult<BatteryState, BatteryEvent>> results = sm
          .sendEvent(Mono.just(MessageBuilder.withPayload(event).build()))
          .collectList()
          .block();

      boolean accepted = results != null && results.stream()
          .anyMatch(r -> r.getResultType() == StateMachineEventResult.ResultType.ACCEPTED);
      return accepted ? Optional.of(sm.getState().getId()) : Optional.empty();
    } finally {
      pool.offer(sm);
    }
  }
}
