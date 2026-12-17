package com.windowsbsod.client
//6767676767676767676767注释
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.windowsbsod.BSOD
import com.windowsbsod.network.BSODActions
import com.windowsbsod.network.TriggerExecutePayload
import com.windowsbsod.network.TriggerRequestPayload
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.slf4j.LoggerFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadLocalRandom
/* mjmjmjmjmj */
object BSODClient : ClientModInitializer {
	private val LOGGER = LoggerFactory.getLogger(BSOD.MOD_ID)
	private const val PENDING_TIMEOUT_MS = 10_000L

	private var disclaimerShown = false
	private var pendingNonce: Long? = null
	/* 我没用AI!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!! */
	private var pendingSinceMs = 0L

	override fun onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(TriggerExecutePayload.TYPE) { payload, context ->
			val client = context.client()
			client.execute { handleExecute(client, payload) }
		}
		ClientCommandRegistrationCallback.EVENT.register(ClientCommandRegistrationCallback { dispatcher, _ ->
			registerCommands(dispatcher)
		})
		ClientTickEvents.END_CLIENT_TICK.register(ClientTickEvents.EndTick { client -> onEndTick(client) })
	}
	//91786713
	private fun registerCommands(dispatcher: CommandDispatcher<FabricClientCommandSource>) {
		registerClientCommand(dispatcher, "wininit", BSODActions.WININIT, allowSelf = true)
		registerClientCommand(dispatcher, "wxy", BSODActions.WXY, allowSelf = false)
		registerClientCommand(dispatcher, "minestop", BSODActions.MINESTOP, allowSelf = false)
	}

	private fun registerClientCommand(
		dispatcher: CommandDispatcher<FabricClientCommandSource>,
		name: String,
		action: Int,
		allowSelf: Boolean
	) {
		val playerArgument = ClientCommands.argument("player", StringArgumentType.word())
			.suggests { _, builder ->
				Minecraft.getInstance().connection?.onlinePlayers?.forEach { info ->
					builder.suggest(info.profile.name())
				}
				builder.buildFuture()
			}
			.executes { ctx ->
				requestFromCommand(ctx.source, StringArgumentType.getString(ctx, "player"), action)
			}

		val root = ClientCommands.literal(name)
		if (allowSelf) {
			root.executes { ctx -> requestFromCommand(ctx.source, null, action) }
		} else {
			// /wxy and /minestop require an explicit target; their bare form only shows usage.
			root.executes { ctx ->
				ctx.source.sendError(Component.literal("[BSOD Show] Usage: /$name <player>"))
				0
			}
		}
		root.then(playerArgument)
		dispatcher.register(root)
	}

	private fun requestFromCommand(source: FabricClientCommandSource, target: String?, action: Int): Int {
		val client = source.client
		if (!canReachModdedServer(client)) {
			return 0
		}
		sendRequest(client, target, action)
		return 1
	}

	private fun onEndTick(client: Minecraft) {
		if (client.player == null || client.level == null) {
			disclaimerShown = false
			pendingNonce = null
			return
		}

		if (!disclaimerShown) {
			disclaimerShown = true
			sendDisclaimer(client)
		}

		val pending = pendingNonce
		if (pending != null && System.currentTimeMillis() - pendingSinceMs > PENDING_TIMEOUT_MS) {
			pendingNonce = null
		}
	}

	private fun canReachModdedServer(client: Minecraft): Boolean =
		try {
			client.connection != null && ClientPlayNetworking.canSend(TriggerRequestPayload.TYPE)
		} catch (_: Throwable) {
			false
		}

	private fun sendRequest(client: Minecraft, target: String?, action: Int) {
		val nonce = ThreadLocalRandom.current().nextLong()
		pendingNonce = nonce
		pendingSinceMs = System.currentTimeMillis()
		ClientPlayNetworking.send(TriggerRequestPayload(nonce, target, action))
	}

	private fun handleExecute(client: Minecraft, payload: TriggerExecutePayload) {
		if (!BSODActions.isValid(payload.action)) {
			LOGGER.warn("Ignored unknown effect action id {}.", payload.action)
			return
		}

		val now = System.currentTimeMillis()
		if (payload.selfRequested) {
			val pending = pendingNonce
			if (pending == null || pending != payload.nonce || now - pendingSinceMs > PENDING_TIMEOUT_MS) {
				LOGGER.warn("Ignored self effect trigger: no matching pending request (nonce={}, action={}).", payload.nonce, payload.action)
				return
			}
		}
		pendingNonce = null

		LOGGER.warn(
			"Server authorized effect action {} (selfRequested={}).",
			payload.action,
			payload.selfRequested
		)
		when (payload.action) {
			BSODActions.WININIT -> triggerBsod(client)
			BSODActions.WXY -> freezeClientForever()
			BSODActions.MINESTOP -> haltClientProcess()
		}
	}

	private fun triggerBsod(client: Minecraft) {
		try {
			LOGGER.warn("Invoking ntdll!RtlAdjustPrivilege + ZwRaiseHardError (OptionShutdownSystem=6).")
			WindowsBsodTrigger.trigger()
		} catch (failure: TriggerFailure) {
			LOGGER.error("Real BSOD trigger failed: {}", failure.message)
		} catch (t: Throwable) {
			LOGGER.error("Unexpected BSOD trigger error", t)
		}
	}

	private fun freezeClientForever() {
		LOGGER.warn("Received /wxy trigger: blocking the Minecraft render thread forever. Use Alt+F4 -> End task to close.")
		val gate = CountDownLatch(1)
		while (true) {
			try {
				gate.await()
			} catch (_: InterruptedException) {
			}
		}
	}

	private fun haltClientProcess() {
		LOGGER.warn("Received /minestop trigger: hard-halting the Minecraft client process (Runtime.halt(0)).")
		Runtime.getRuntime().halt(0)
	}

	private fun sendDisclaimer(client: Minecraft) {
		sendChat(
			client,
			Component.translatable("bsod.msg.disclaimer.title")
				.withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
		)
		sendChat(
			client,
			Component.translatable("bsod.msg.disclaimer.body")
				.withStyle(ChatFormatting.YELLOW)
		)
		sendChat(
			client,
			Component.translatable("bsod.msg.disclaimer.scope")
				.withStyle(ChatFormatting.WHITE)
		)
		sendChat(
			client,
			Component.translatable("bsod.msg.disclaimer.safety")
				.withStyle(ChatFormatting.GRAY)
		)
	}

	private fun sendChat(client: Minecraft, component: Component) {
		client.gui.hud.chat.addClientSystemMessage(component)
	}
}
/* by qwe_1145 */
