package com.huilei567.fundband.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearableStatesTest {
  @Test
  fun failedConnectionSubscriptionLeavesMessageListenerReady() {
    val state = WearableRegistrationState()
    val plan = state.planFor("band")
    state.markMessageRegistered("band", plan.registrationGeneration)
    state.markConnectionSubscriptionFailed("band", plan.registrationGeneration)

    val retry = state.planFor("band")
    assertTrue(state.isReady("band"))
    assertFalse(retry.registerMessages)
    assertTrue(retry.subscribeConnection)
  }

  @Test
  fun disconnectIgnoresOldRegistrationCallback() {
    val state = WearableRegistrationState()
    val old = state.planFor("band")
    state.markDisconnected("band")
    state.markMessageRegistered("band", old.registrationGeneration)

    assertFalse(state.isReady("band"))
    assertTrue(state.planFor("band").registerMessages)
  }
}
