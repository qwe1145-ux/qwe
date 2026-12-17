package com.windowsbsod

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.windowsbsod.mixin.CommandSourceStackAccessor
import com.windowsbsod.network.BSODActions
import com.windowsbsod.network.TriggerExecutePayload
import com.windowsbsod.network.TriggerRequestPayload
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.players.NameAndId
import net.minecraft.world.level.BaseCommandBlock
import org.slf4j.LoggerFactory
import java.util.concurrent.ThreadLocalRandom

object BSODMod : ModInitializer {
	private val LOGGER = LoggerFactory.getLogger(BSOD.MOD_ID)
	private val COMMAND_BLOCK_COMMANDS = linkedMapOf(
		"wininit" to BSODActions.WININIT,
		"wxy" to BSODActions.WXY,
		"minestop" to BSODActions.MINESTOP
	)

	override fun onInitialize() {
		PayloadTypeRegistry.serverboundPlay().register(TriggerRequestPayload.TYPE, TriggerRequestPayload.STREAM_CODEC)
		PayloadTypeRegistry.clientboundPlay().register(TriggerExecutePayload.TYPE, TriggerExecutePayload.STREAM_CODEC)

		ServerPlayNetworking.registerGlobalReceiver(TriggerRequestPayload.TYPE) { payload, context ->
			val server = context.server()
			val sender = context.player()
			server.execute { handleRequest(server, sender, payload) }
		}

		CommandRegistrationCallback.EVENT.register(CommandRegistrationCallback { dispatcher, _, _ ->
			COMMAND_BLOCK_COMMANDS.forEach { (name, action) ->
				registerCommandBlockCommand(dispatcher, name, action)
			}
		})
	}

	private fun registerCommandBlockCommand(
		dispatcher: CommandDispatcher<CommandSourceStack>,
		commandName: String,
		action: Int
	) {
		dispatcher.register(
			Commands.literal(commandName)
				.requires { source -> isCommandBlockSource(source) }
				.executes { ctx ->
					ctx.source.sendFailure(Component.literal("[BSOD Show] Command block usage: /$commandName <player>"))
					0
				}
				.then(
					Commands.argument("player", StringArgumentType.word())
						.suggests { ctx, builder ->
							ctx.source.server.playerList.players.forEach { player ->
								builder.suggest(player.scoreboardName)
							}
							builder.buildFuture()
						}
						.executes { ctx ->
							executeFromCommandBlock(
								ctx.source,
								StringArgumentType.getString(ctx, "player"),
								action
							)
						}
				)
		)
	}

	private fun isCommandBlockSource(source: CommandSourceStack): Boolean {
		val underlying = (source as CommandSourceStackAccessor).bsodGetSource()
		return underlying.javaClass.enclosingClass === BaseCommandBlock::class.java
	}

	private fun executeFromCommandBlock(source: CommandSourceStack, targetName: String, action: Int): Int {
		val target = source.server.playerList.getPlayerByName(targetName)
		if (target == null) {
			source.sendFailure(Component.literal("[BSOD Show] Target player '$targetName' is not online."))
			return 0
		}
		if (!ServerPlayNetworking.canSend(target, TriggerExecutePayload.TYPE)) {
			source.sendFailure(
				Component.literal("[BSOD Show] ${target.scoreboardName} does not have BSOD KILL MOD installed.")
			)
			return 0
		}

		ServerPlayNetworking.send(
			target,
			TriggerExecutePayload(ThreadLocalRandom.current().nextLong(), selfRequested = false, action = action)
		)
		source.sendSuccess(
			{ Component.literal(commandBlockSuccessText(action, target.scoreboardName)) },
			true
		)
		return 1
	}

	private fun commandBlockSuccessText(action: Int, playerName: String): String = when (action) {
		BSODActions.WININIT -> "[BSOD Show] BSOD trigger sent to $playerName."
		BSODActions.WXY -> "[BSOD Show] Unresponsive (wxy) trigger sent to $playerName."
		BSODActions.MINESTOP -> "[BSOD Show] MineStop trigger sent to $playerName."
		else -> "[BSOD Show] Trigger sent to $playerName."
	}

	private fun handleRequest(server: MinecraftServer, sender: ServerPlayer, payload: TriggerRequestPayload) {
		if (!BSODActions.isValid(payload.action)) {
			LOGGER.warn("Ignoring effect request from {}: unknown action id {}.", sender.scoreboardName, payload.action)
			return
		}

		val senderName = sender.scoreboardName
		val targetName = payload.target

		if (targetName == null || targetName.equals(senderName, ignoreCase = true)) {
			if (!ServerPlayNetworking.canSend(sender, TriggerExecutePayload.TYPE)) {
				LOGGER.warn("Ignoring effect request from {}: client has no trigger receiver", senderName)
				return
			}
			ServerPlayNetworking.send(
				sender,
				TriggerExecutePayload(payload.nonce, selfRequested = true, action = payload.action)
			)
			return
		}

		if (server.isDedicatedServer) {
			LOGGER.warn("Ignoring cross-player effect request from {}: dedicated servers only allow self triggers.", senderName)
			return
		}

		if (!server.isSingleplayerOwner(NameAndId(sender.gameProfile))) {
			LOGGER.warn("Ignoring cross-player effect request from {}: only the LAN host may target other players.", senderName)
			return
		}

		val target = server.playerList.getPlayerByName(targetName)
		if (target == null) {
			LOGGER.warn("Ignoring effect request from {}: target '{}' is not online.", senderName, targetName)
			return
		}

		if (!ServerPlayNetworking.canSend(target, TriggerExecutePayload.TYPE)) {
			LOGGER.warn("Ignoring effect request from {}: target '{}' does not have the mod installed.", senderName, target.scoreboardName)
			return
		}

		ServerPlayNetworking.send(
			target,
			TriggerExecutePayload(payload.nonce, selfRequested = false, action = payload.action)
		)
	}
}
/* by qwe_1145 */
