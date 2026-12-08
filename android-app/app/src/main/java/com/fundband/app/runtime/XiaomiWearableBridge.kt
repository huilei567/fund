package com.fundband.app.runtime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fundband.app.data.FundRepository
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.exception.AppNotInstalledException
import com.xiaomi.xms.wearable.exception.DeviceDisconnectedException
import com.xiaomi.xms.wearable.exception.PermissionDeniedException
import com.xiaomi.xms.wearable.exception.SignatureVerifyFailedException
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.node.DataItem
import com.xiaomi.xms.wearable.node.DataSubscribeResult
import com.xiaomi.xms.wearable.node.OnDataChangedListener
import com.xiaomi.xms.wearable.node.Node
import com.xiaomi.xms.wearable.service.OnServiceConnectionListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/** Android 和手环之间的基金快照通信。日常设备连接由小米运动健康维持。 */
class XiaomiWearableBridge(
  context: Context,
  private val repository: FundRepository,
) {
  private val appContext = context.applicationContext
  private val serviceApi = Wearable.getServiceApi(appContext)
  private val nodeApi = Wearable.getNodeApi(appContext)
  private val authApi = Wearable.getAuthApi(appContext)
  private val messageApi = Wearable.getMessageApi(appContext)
  private val registrationState = WearableRegistrationState()
  private val refreshState = WearableRefreshState()
  private val mainHandler = Handler(Looper.getMainLooper())
  private val snapshotScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var activeNode: Node? = null
  private var wearAppCheck = 0L
  private val checkTimeout = Runnable { publishStatus(false, "连接检查超时") }

  fun start() {
    serviceApi.registerServiceConnectionListener(serviceListener)
    refresh()
  }

  fun refreshIfDisconnected() {
    val state = repository.state.value
    if (!state.bandConnected && !state.bandChecking) refresh()
  }

  fun checkConnection() {
    repository.setBandChecking(true)
    mainHandler.removeCallbacks(checkTimeout)
    mainHandler.postDelayed(checkTimeout, CONNECTION_CHECK_TIMEOUT_MS)
    refresh(requestPermission = true)
  }

  fun stop() {
    serviceApi.unregisterServiceConnectionListener(serviceListener)
    snapshotScope.coroutineContext.cancelChildren()
    updateActiveNode(null)
    refreshState.invalidate()
    publishStatus(false)
  }

  private fun refresh(requestPermission: Boolean = false) {
    val generation = refreshState.begin()
    nodeApi.connectedNodes
      .addOnSuccessListener { nodes ->
        if (!refreshState.isCurrent(generation)) return@addOnSuccessListener
        val node = nodes.firstOrNull()
        updateActiveNode(node)
        if (node == null) {
          publishStatus(false, "小米运动健康未返回已连接的手环")
        } else {
          checkPermission(node, generation, requestPermission)
        }
      }
      .addOnFailureListener { failure ->
        if (!refreshState.isCurrent(generation)) return@addOnFailureListener
        updateActiveNode(null)
        publishFailure("设备查询", "无法读取小米运动健康的设备列表", failure)
      }
  }

  private fun checkPermission(node: Node, generation: Long, requestPermission: Boolean) {
    authApi.checkPermission(node.id, Permission.DEVICE_MANAGER)
      .addOnSuccessListener { granted ->
        if (!refreshState.isCurrent(generation)) return@addOnSuccessListener
        when {
          granted -> registerListeners(node, generation)
          requestPermission -> requestDevicePermission(node, generation)
          else -> publishStatus(false, "应用通信未授权，请点「检查连接」")
        }
      }
      .addOnFailureListener { failure ->
        if (refreshState.isCurrent(generation)) publishFailure("权限检查", "无法检查应用通信权限", failure)
      }
  }

  private fun requestDevicePermission(node: Node, generation: Long) {
    authApi.requestPermission(node.id, Permission.DEVICE_MANAGER)
      .addOnSuccessListener { permissions ->
        if (!refreshState.isCurrent(generation)) return@addOnSuccessListener
        if (Permission.DEVICE_MANAGER in permissions) {
          registerListeners(node, generation)
        } else {
          publishStatus(false, "应用通信未授权")
        }
      }
      .addOnFailureListener { failure ->
        if (refreshState.isCurrent(generation)) publishFailure("权限申请", "无法取得应用通信权限", failure)
      }
  }

  private fun registerListeners(node: Node, generation: Long, attempt: Int = 0) {
    val plan = registrationState.planFor(node.id)
    if (plan.registerMessages) {
      messageApi.addListener(node.id, messageListener)
        .addOnSuccessListener {
          if (!registrationState.isCurrent(node.id, plan.registrationGeneration)) return@addOnSuccessListener
          registrationState.markMessageRegistered(node.id, plan.registrationGeneration)
          checkWearApp(node, plan.registrationGeneration)
        }
        .addOnFailureListener { failure ->
          if (!registrationState.isCurrent(node.id, plan.registrationGeneration)) return@addOnFailureListener
          registrationState.markMessageRegistrationFailed(node.id, plan.registrationGeneration)
          val delay = refreshState.connectionRetryDelayMs(attempt)
          if (delay != null && failure is DeviceDisconnectedException && refreshState.isCurrent(generation)) {
            mainHandler.postDelayed(
              {
                if (refreshState.isCurrent(generation) && activeNode?.id == node.id) {
                  registerListeners(node, generation, attempt + 1)
                }
              },
              delay,
            )
          } else {
            publishFailure("消息监听", "无法监听手环的同步请求", failure)
          }
        }
    } else if (registrationState.isReady(node.id)) {
      checkWearApp(node, plan.registrationGeneration)
    }
    if (plan.subscribeConnection) {
      nodeApi.subscribe(node.id, DataItem.ITEM_CONNECTION, connectionListener)
        .addOnSuccessListener {
          registrationState.markConnectionSubscribed(node.id, plan.registrationGeneration)
        }
        .addOnFailureListener { failure ->
          registrationState.markConnectionSubscriptionFailed(node.id, plan.registrationGeneration)
          Log.w(TAG, "设备连接订阅失败 (${failure.javaClass.simpleName})")
        }
    }
  }

  // 安装查询用于提供诊断。已注册的监听继续接收实际的同步请求。
  private fun checkWearApp(node: Node, generation: Long) {
    val check = ++wearAppCheck
    if (registrationState.hasConfirmedCommunication(node.id)) {
      publishStatus(true, "已向手环发送基金数据")
      return
    }
    nodeApi.isWearAppInstalled(node.id)
      .addOnSuccessListener { installed ->
        if (check != wearAppCheck || !registrationState.isCurrent(node.id, generation)) return@addOnSuccessListener
        if (installed) publishStatus(true, "等待手环的同步请求")
        else publishStatus(false, "小米运动健康未识别到手环端基金看板")
      }
      .addOnFailureListener { failure ->
        if (check == wearAppCheck && registrationState.isCurrent(node.id, generation)) {
          publishFailure("手环应用查询", "无法检查手环应用安装状态", failure)
        }
      }
  }

  private fun updateActiveNode(node: Node?) {
    val previous = activeNode
    if (previous?.id == node?.id) return
    if (previous != null) {
      messageApi.removeListener(previous.id)
      nodeApi.unsubscribe(previous.id, DataItem.ITEM_CONNECTION)
    }
    registrationState.clear()
    activeNode = node
  }

  private fun publishStatus(connected: Boolean, detail: String? = null) {
    mainHandler.removeCallbacks(checkTimeout)
    repository.setBandConnected(connected, detail)
  }

  private fun publishFailure(stage: String, fallback: String, failure: Exception) {
    Log.w(TAG, "$stage 失败 (${failure.javaClass.simpleName})")
    val detail = when (failure) {
      is AppNotInstalledException -> "未识别到手环端基金看板"
      is DeviceDisconnectedException -> "穿戴设备通信已断开"
      is PermissionDeniedException -> "应用通信未授权"
      is SignatureVerifyFailedException -> "手机和手环安装包的签名不一致"
      else -> fallback
    }
    publishStatus(false, detail)
  }

  private fun handleIncoming(nodeId: String, bytes: ByteArray) {
    if (activeNode?.id != nodeId) return
    val request = FundSnapshotProtocol.parseRequest(bytes.toString(Charsets.UTF_8))
    if (request == null) {
      Log.w(TAG, "收到无法识别的手环同步请求")
      return
    }
    wearAppCheck += 1

    val profit = request.profit
    if (profit != null) repository.refreshProfit(profit.code, request.refresh)
    if (request.refresh && profit == null) repository.requestManualRefresh() else repository.runDueChecks()

    snapshotScope.launch {
      val state = repository.state.value
      val payload = FundSnapshotProtocol.build(
        state = state,
        nonce = request.nonce,
        refreshing = request.refresh || (profit == null && state.refreshing),
        profit = profit,
      )
      mainHandler.post {
        if (activeNode?.id != nodeId) return@post
        messageApi.sendMessage(nodeId, payload.toByteArray(Charsets.UTF_8))
          .addOnSuccessListener {
            if (activeNode?.id == nodeId) {
              wearAppCheck += 1
              registrationState.setCommunicationConfirmed(nodeId, true)
              publishStatus(true, "已向手环发送基金数据")
            }
          }
          .addOnFailureListener { failure ->
            if (activeNode?.id == nodeId) {
              wearAppCheck += 1
              registrationState.setCommunicationConfirmed(nodeId, false)
              publishFailure("数据回传", "已收到手环请求，回传基金数据失败", failure)
            }
          }
      }
    }
  }

  private val messageListener = OnMessageReceivedListener { nodeId, bytes ->
    mainHandler.post { handleIncoming(nodeId, bytes) }
  }

  private val connectionListener = OnDataChangedListener { nodeId, _, result ->
    mainHandler.post {
      if (activeNode?.id != nodeId) return@post
      if (result.connectedStatus == DataSubscribeResult.RESULT_CONNECTION_CONNECTED) {
        refreshIfDisconnected()
      } else {
        refreshState.invalidate()
        registrationState.markDisconnected(nodeId)
        publishStatus(false, "穿戴设备通信已断开")
      }
    }
  }

  private val serviceListener = object : OnServiceConnectionListener {
    override fun onServiceConnected() {
      mainHandler.post { refreshIfDisconnected() }
    }

    override fun onServiceDisconnected() {
      mainHandler.post {
        refreshState.invalidate()
        registrationState.clear()
        activeNode = null
        publishStatus(false, "与小米运动健康的通信服务已断开")
      }
    }
  }

  private companion object {
    const val TAG = "FundBandWearable"
    const val CONNECTION_CHECK_TIMEOUT_MS = 12_000L
  }
}
