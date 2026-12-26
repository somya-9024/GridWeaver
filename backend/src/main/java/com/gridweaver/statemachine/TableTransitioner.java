package com.gridweaver.statemachine;

import com.gridweaver.model.BatteryEvent;
import com.gridweaver.model.BatteryState;
import java.util.Optional;

/** Plain-Java transitioner backed by {@link BatteryTransitions}; used in tests and as a fallback. */
public final class TableTransitioner implements BatteryTransitioner {
  @Override
  public Optional<BatteryState> fire(BatteryState current, BatteryEvent event) {
    return BatteryTransitions.next(current, event);
  }
}
