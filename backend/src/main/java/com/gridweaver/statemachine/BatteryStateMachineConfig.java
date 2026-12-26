package com.gridweaver.statemachine;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.EnumSet;
import org.springframework.context.annotation.Configuration;
import org.springframework.statemachine.config.EnableStateMachineFactory;
import org.springframework.statemachine.config.EnumStateMachineConfigurerAdapter;
import org.springframework.statemachine.config.builders.StateMachineConfigurationConfigurer;
import org.springframework.statemachine.config.builders.StateMachineStateConfigurer;
import org.springframework.statemachine.config.builders.StateMachineTransitionConfigurer;

/**
 * Spring State Machine definition for one battery: IDLE / CHARGING / DISCHARGING / FAULT. The
 * transitions are generated from {@link BatteryTransitions#TABLE}, so the graph has a single source
 * of truth shared with the plain-Java tests.
 */
@Configuration
@EnableStateMachineFactory
public class BatteryStateMachineConfig
    extends EnumStateMachineConfigurerAdapter<BatteryState, BatteryEvent> {

  @Override
  public void configure(StateMachineConfigurationConfigurer<BatteryState, BatteryEvent> config)
      throws Exception {
    config.withConfiguration().autoStartup(false);
  }

  @Override
  public void configure(StateMachineStateConfigurer<BatteryState, BatteryEvent> states)
      throws Exception {
    states.withStates()
        .initial(BatteryState.IDLE)
        .states(EnumSet.allOf(BatteryState.class));
  }

  @Override
  public void configure(StateMachineTransitionConfigurer<BatteryState, BatteryEvent> transitions)
      throws Exception {
    for (BatteryTransitions.Row r : BatteryTransitions.TABLE) {
      transitions.withExternal().source(r.from()).target(r.to()).event(r.event());
    }
  }
}
