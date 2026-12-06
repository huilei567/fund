package com.fundband.app.runtime

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.fundband.app.data.FundRepository
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.node.DataItem
import com.xiaomi.xms.wearable.node.OnDataChangedListener
import com.xiaomi.xms.wearable.node.Node
import java.util.concurrent.atomic.AtomicBoolean

enum class BandConnectionCheckResult { Connected, NotConnected, PermissionDenied }

private class PendingBandConnectionCheck(
  private val callback: (BandConnectionCheckResult) -> Unit,
) {
  private val completed = AtomicBoolean(false)
  private val timeoutArmed = AtomicBoolean(false)

  fun complete(result: BandConnectionCheckResult) {
    if (completed.compareAndSet(false, true)) callback(result)
  }

  fun armTimeout(): Boolean = timeoutArmed.compareAndSet(false, true)
}

/**
 * Android → 小米手环直连桥。只回应手环的 fund_request 并回传快照，
 * 不接受手环下发的任何控制数据。日常连接由小米运动健康维持。
 */
class XiaomiWearableBridge(
  context: Context,
  private val repository: FundRepository,
) {
  private val appContext = context.applicationContext
  private val nodeApi = Wearable.getNodeApi(appContext)
  private val authApi = Wearable.getAuthApi(appContext)
  private val messageApi = Wearable.getMessageApi(appContext)
  private val registrationState = WearableRegistrationState()
  private val refreshState = WearableRefreshState()
  private val mainHandler = Handler(Looper.getMainLooper())
  private var activeNode: Node? = null

  fun start() {
    refresh()
  }

  fun checkConnection(onResult: (BandConnectionCheckResult) -> Unit) {
    refresh(
      requestPermissionIfNeeded = true,
      restartRegistration = true,
      check = PendingBandConnectionCheck(onResult),
    )
  }

  fun stop() {
    activeNode?.let(::unregisterListeners)
    repository.setBandConnected(false)
    activeNode = null
    registrationState.clear()
    refreshState.invalidate()
  }

  private fun refresh() {
    refresh(requestPermissionIfNeeded = false, restartRegistration = false, check = null)
  }

  private fun refresh(
    requestPermissionIfNeeded: Boolean,
    restartRegistration: Boolean,
    check: PendingBandConnectionCheck?,
  ) {
    val refreshGeneration = refreshState.begin()
    nodeApi.connectedNodes
      .addOnSuccessListener { nodes ->
        if (!refreshState.isCurrent(refreshGeneration)) return@addOnSuccessListener
        val node = nodes.firstOrNull()
        updateActiveNode(node)
        if (node == null) {
          publishDisconnected(check)
          return@addOnSuccessListener
        }
        nodeApi.isWearAppInstalled(node.id).addOnSuccessListener { installed ->
          if (!refreshState.isCurrent(refreshGeneration)) return@addOnSuccessListener
          if (!installed) {
            publishDisconnected(check)
            return@addOnSuccessListener
          }
          authApi
            .checkPermissions(node.id, REQUIRED_PERMISSIONS)
            .addOnSuccessListener { granted ->
              if (!refreshState.isCurrent(refreshGeneration)) return@addOnSuccessListener
              if (granted.size < REQUIRED_PERMISSIONS.size || granted.any { !it }) {
                if (requestPermissionIfNeeded) {
                  requestPermissionForNode(node, refreshGeneration) { permissionGranted ->
                    if (permissionGranted) {
                      startConnectionProbe(node, refreshGeneration, restartRegistration, check)
                    } else {
                      repository.setBandConnected(false)
                      check?.complete(BandConnectionCheckResult.PermissionDenied)
                    }
                  }
                } else {
                  publishDisconnected(check)
                }
                return@addOnSuccessListener
              }
              startConnectionProbe(node, refreshGeneration, restartRegistration, check)
            }
            .addOnFailureListener {
              if (refreshState.isCurrent(refreshGeneration)) publishDisconnected(check)
            }
        }.addOnFailureListener {
          if (refreshState.isCurrent(refreshGeneration)) publishDisconnected(check)
        }
      }
      .addOnFailureListener {
        if (refreshState.isCurrent(refreshGeneration)) {
          activeNode = null
          publishDisconnected(check)
        }
      }
  }

  private fun requestPermissionForNode(
    node: Node,
    refreshGeneration: Long,
    onResult: (Boolean) -> Unit,
  ) {
    authApi
      .requestPermission(node.id, Permission.DEVICE_MANAGER, Permission.NOTIFY)
      .addOnSuccessListener {
        if (refreshState.isCurrent(refreshGeneration) && activeNode?.id == node.id) onResult(true)
      }
      .addOnFailureListener {
        if (refreshState.isCurrent(refreshGeneration) && activeNode?.id == node.id) onResult(false)
      }
  }

  private fun startConnectionProbe(
    node: Node,
    refreshGeneration: Long,
    restartRegistration: Boolean,
    check: PendingBandConnectionCheck?,
  ) {
    if (check?.armTimeout() == true) {
      mainHandler.postDelayed(
        {
          if (refreshState.isCurrent(refreshGeneration) && activeNode?.id == node.id) {
            if (registrationState.isReady(node.id)) {
              check.complete(BandConnectionCheckResult.Connected)
            } else {
              repository.setBandConnected(false)
              check.complete(BandConnectionCheckResult.NotConnected)
            }
          }
        },
        CONNECTION_CHECK_TIMEOUT_MS,
      )
    }
    probeConnection(node, refreshGeneration, attempt = 0, restartRegistration, check)
  }

  private fun probeConnection(
    node: Node,
    refreshGeneration: Long,
    attempt: Int,
    restartRegistration: Boolean,
    check: PendingBandConnectionCheck?,
  ) {
    if (!refreshState.isCurrent(refreshGeneration) || activeNode?.id != node.id) return
    nodeApi.query(node.id, DataItem.ITEM_CONNECTION)
      .addOnSuccessListener { state ->
        if (!refreshState.isCurrent(refreshGeneration) || activeNode?.id != node.id) return@addOnSuccessListener
        if (state.isConnected) {
          registerListeners(node, refreshGeneration, attempt, restartRegistration, check)
        } else if (registrationState.hasConfirmedCommunication(node.id)) {
          repository.setBandConnected(true)
          check?.complete(BandConnectionCheckResult.Connected)
        } else {
          repository.setBandConnected(false)
          scheduleConnectionProbe(node, refreshGeneration, attempt, restartRegistration, check)
        }
      }
      .addOnFailureListener {
        if (!refreshState.isCurrent(refreshGeneration) || activeNode?.id != node.id) return@addOnFailureListener
        if (registrationState.hasConfirmedCommunication(node.id)) {
          repository.setBandConnected(true)
          check?.complete(BandConnectionCheckResult.Connected)
        } else {
          repository.setBandConnected(false)
          scheduleConnectionProbe(node, refreshGeneration, attempt, restartRegistration, check)
        }
      }
  }

  private fun scheduleConnectionProbe(
    node: Node,
    refreshGeneration: Long,
    attempt: Int,
    restartRegistration: Boolean,
    check: PendingBandConnectionCheck?,
  ) {
    val delayMs = refreshState.connectionRetryDelayMs(attempt)
    if (delayMs == null) {
      check?.complete(BandConnectionCheckResult.NotConnected)
      return
    }
    mainHandler.postDelayed(
      {
        if (refreshState.isCurrent(refreshGeneration) && activeNode?.id == node.id) {
          probeConnection(node, refreshGeneration, attempt + 1, restartRegistration, check)
        }
      },
      delayMs,
    )
  }

  private fun registerListeners(
    node: Node,
    refreshGeneration: Long,
    attempt: Int,
    restartRegistration: Boolean,
    check: PendingBandConnectionCheck?,
  ) {
    if (restartRegistration) unregisterListeners(node)
    val plan = registrationState.planFor(node.id, restart = restartRegistration)
    if (plan.registerMessages) {
      messageApi
        .addListener(node.id, messageListener)
        .addOnSuccessListener {
          if (!isCurrentRegistration(node.id, refreshGeneration, plan.registrationGeneration)) return@addOnSuccessListener
          registrationState.markMessageRegistered(node.id, plan.registrationGeneration)
          publishRegistrationState(node.id, refreshGeneration, plan.registrationGeneration, check)
        }
        .addOnFailureListener {
          handleRegistrationFailure(node, refreshGeneration, plan.registrationGeneration, attempt, check)
        }
    }
    if (plan.subscribeConnection) {
      nodeApi
        .subscribe(node.id, DataItem.ITEM_CONNECTION, connectionListener)
        .addOnSuccessListener {
          if (!isCurrentRegistration(node.id, refreshGeneration, plan.registrationGeneration)) return@addOnSuccessListener
          registrationState.markConnectionSubscribed(node.id, plan.registrationGeneration)
          publishRegistrationState(node.id, refreshGeneration, plan.registrationGeneration, check)
        }
        .addOnFailureListener {
          handleRegistrationFailure(node, refreshGeneration, plan.registrationGeneration, attempt, check)
        }
    }
    publishRegistrationState(node.id, refreshGeneration, plan.registrationGeneration, check)
  }

  private fun handleRegistrationFailure(
    node: Node,
    refreshGeneration: Long,
    registrationGeneration: Long,
    attempt: Int,
    check: PendingBandConnectionCheck?,
  ) {
    if (!isCurrentRegistration(node.id, refreshGeneration, registrationGeneration)) return
    registrationState.markDisconnected(node.id, registrationGeneration)
    repository.setBandConnected(false)
    scheduleConnectionProbe(node, refreshGeneration, attempt, restartRegistration = false, check)
  }

  private fun isCurrentRegistration(
    nodeId: String,
    refreshGeneration: Long,
    registrationGeneration: Long,
  ): Boolean =
    refreshState.isCurrent(refreshGeneration) &&
      activeNode?.id == nodeId &&
      registrationState.isCurrent(nodeId, registrationGeneration)

  private fun updateActiveNode(node: Node?) {
    val previous = activeNode
    if (previous?.id == node?.id) return
    if (previous != null) unregisterListeners(previous)
    registrationState.clear()
    activeNode = node
  }

  private fun unregisterListeners(node: Node) {
    messageApi.removeListener(node.id)
    nodeApi.unsubscribe(node.id, DataItem.ITEM_CONNECTION)
  }

  private fun publishRegistrationState(
    nodeId: String,
    refreshGeneration: Long,
    registrationGeneration: Long,
    check: PendingBandConnectionCheck?,
  ) {
    if (!isCurrentRegistration(nodeId, refreshGeneration, registrationGeneration)) return
    val connected = registrationState.isReady(nodeId)
    repository.setBandConnected(connected)
    if (connected) check?.complete(BandConnectionCheckResult.Connected)
  }

  private fun publishDisconnected(check: PendingBandConnectionCheck?) {
    repository.setBandConnected(false)
    check?.complete(BandConnectionCheckResult.NotConnected)
  }

  private fun handleIncoming(nodeId: String, bytes: ByteArray) {
    val node = activeNode?.takeIf { it.id == nodeId } ?: return
    val request = FundSnapshotProtocol.parseRequest(bytes.toString(Charsets.UTF_8)) ?: return
    registrationState.markCommunicationConfirmed(nodeId)
    repository.setBandConnected(true)

    val state = repository.state.value
    val payload =
      FundSnapshotProtocol.build(
        state = state,
        nonce = request.nonce,
        refreshing = state.refreshing || request.refresh,
      )
    messageApi.sendMessage(node.id, payload.toByteArray(Charsets.UTF_8))

    if (request.refresh) repository.requestManualRefresh() else repository.runDueChecks()
  }

  private val messageListener = OnMessageReceivedListener { nodeId, bytes -> handleIncoming(nodeId, bytes) }

  private val connectionListener = OnDataChangedListener { nodeId, _, result ->
    if (activeNode?.id != nodeId) return@OnDataChangedListener
    if (result.connectedStatus == 1) {
      refresh()
    } else {
      refreshState.invalidate()
      registrationState.markDisconnected(nodeId)
      repository.setBandConnected(false)
    }
  }

  private companion object {
    val REQUIRED_PERMISSIONS = arrayOf(Permission.DEVICE_MANAGER, Permission.NOTIFY)
    const val CONNECTION_CHECK_TIMEOUT_MS = 10_000L
  }
}
