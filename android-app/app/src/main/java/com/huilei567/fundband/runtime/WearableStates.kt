package com.huilei567.fundband.runtime

internal data class WearableRegistrationPlan(
  val registerMessages: Boolean,
  val subscribeConnection: Boolean,
  val registrationGeneration: Long,
)

/** 记录手环节点注册状态，避免重复注册与旧回调覆盖新状态。 */
internal class WearableRegistrationState {
  private var nodeId: String? = null
  private var registrationGeneration = 0L
  private var messagesRegistered = false
  private var messageRegistrationPending = false
  private var connectionSubscribed = false
  private var connectionSubscriptionPending = false
  private var communicationConfirmed = false

  fun planFor(nodeId: String): WearableRegistrationPlan {
    if (this.nodeId != nodeId) {
      this.nodeId = nodeId
      registrationGeneration += 1
      resetRegistrationFlags()
    }
    val plan =
      WearableRegistrationPlan(
        registerMessages = !messagesRegistered && !messageRegistrationPending,
        subscribeConnection = !connectionSubscribed && !connectionSubscriptionPending,
        registrationGeneration = registrationGeneration,
      )
    if (plan.registerMessages) messageRegistrationPending = true
    if (plan.subscribeConnection) connectionSubscriptionPending = true
    return plan
  }

  fun markMessageRegistered(nodeId: String, generation: Long) {
    if (!isCurrent(nodeId, generation)) return
    messageRegistrationPending = false
    messagesRegistered = true
  }

  fun markMessageRegistrationFailed(nodeId: String, generation: Long) {
    if (isCurrent(nodeId, generation)) messageRegistrationPending = false
  }

  fun markConnectionSubscribed(nodeId: String, generation: Long) {
    if (!isCurrent(nodeId, generation)) return
    connectionSubscriptionPending = false
    connectionSubscribed = true
  }

  fun markConnectionSubscriptionFailed(nodeId: String, generation: Long) {
    if (isCurrent(nodeId, generation)) connectionSubscriptionPending = false
  }

  fun markDisconnected(nodeId: String) {
    if (this.nodeId != nodeId) return
    registrationGeneration += 1
    resetRegistrationFlags()
  }

  fun setCommunicationConfirmed(nodeId: String, confirmed: Boolean) {
    if (this.nodeId == nodeId) communicationConfirmed = confirmed
  }

  fun hasConfirmedCommunication(nodeId: String): Boolean =
    this.nodeId == nodeId && communicationConfirmed

  fun isReady(nodeId: String): Boolean =
    this.nodeId == nodeId && messagesRegistered

  fun clear() {
    nodeId = null
    registrationGeneration += 1
    resetRegistrationFlags()
  }

  fun isCurrent(nodeId: String, generation: Long): Boolean =
    this.nodeId == nodeId && registrationGeneration == generation

  private fun resetRegistrationFlags() {
    messagesRegistered = false
    messageRegistrationPending = false
    connectionSubscribed = false
    connectionSubscriptionPending = false
    communicationConfirmed = false
  }
}

internal class WearableRefreshState {
  private var generation = 0L

  fun begin(): Long {
    generation += 1
    return generation
  }

  fun isCurrent(refreshGeneration: Long): Boolean = refreshGeneration == generation

  fun invalidate() {
    generation += 1
  }

  fun connectionRetryDelayMs(attempt: Int): Long? = CONNECTION_RETRY_DELAYS_MS.getOrNull(attempt)

  private companion object {
    val CONNECTION_RETRY_DELAYS_MS = longArrayOf(1_000L, 2_000L, 4_000L)
  }
}
