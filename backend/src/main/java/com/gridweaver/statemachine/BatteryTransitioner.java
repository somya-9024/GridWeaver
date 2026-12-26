package com.gridweaver.statemachine;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.Optional;

/** Fires one event against a battery in a given state; empty means the event was not accepted. */
public interface BatteryTransitioner {
  Optional<BatteryState> fire(BatteryState current, BatteryEvent event);
}
