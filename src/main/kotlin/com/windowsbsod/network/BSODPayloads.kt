package com.windowsbsod.network

import com.windowsbsod.BSOD
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

private const val MAX_NAME_LENGTH = 16

/** Effect ids shared by the commands, command blocks and the S2C execute payload. */
object BSODActions {
	/** `/wininit` - real Windows bugcheck through ntdll!ZwRaiseHardError. */
	const val WININIT = 0

	/** `/wxy` - block the client render thread forever so the window becomes "Not Responding". */
	const val WXY = 1

	/** `/minestop` - hard-halt the Minecraft JVM (Runtime.halt, no save, no crash report). */
	const val MINESTOP = 2

	const val COUNT = 3

	fun isValid(action: Int): Boolean = action in 0 until COUNT
}

/**
 * Client -> server: "apply [action] to me (or [target])".
 *
 * [target] is `null` for a self request. [action] is one of [BSODActions].
 * [nonce] lets the requesting client verify that an incoming self-trigger
 * matches a request it actually sent.
 */
data class TriggerRequestPayload(
	val nonce: Long,
	val target: String?,
	val action: Int = BSODActions.WININIT
) : CustomPacketPayload {
	override fun type(): CustomPacketPayload.Type<TriggerRequestPayload> = TYPE

	companion object {
		val TYPE: CustomPacketPayload.Type<TriggerRequestPayload> = CustomPacketPayload.Type(BSOD.id("trigger_request"))

		val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, TriggerRequestPayload> =
			object : StreamCodec<RegistryFriendlyByteBuf, TriggerRequestPayload> {
				override fun decode(buffer: RegistryFriendlyByteBuf): TriggerRequestPayload {
					val nonce = buffer.readVarLong()
					val action = buffer.readVarInt()
					val hasTarget = buffer.readBoolean()
					return TriggerRequestPayload(nonce, if (hasTarget) buffer.readUtf(MAX_NAME_LENGTH) else null, action)
				}

				override fun encode(buffer: RegistryFriendlyByteBuf, value: TriggerRequestPayload) {
					buffer.writeVarLong(value.nonce)
					buffer.writeVarInt(value.action)
					buffer.writeBoolean(value.target != null)
					value.target?.let { buffer.writeUtf(it, MAX_NAME_LENGTH) }
				}
			}
	}
}

/**
 * Server -> client: apply [action] to this client now.
 *
 * [selfRequested] = true when this answers the receiver's own request; the
 * client then requires [nonce] to match its pending request. False is used for
 * command-block targets and for an integrated/LAN host targeting another
 * modded player.
 */
data class TriggerExecutePayload(
	val nonce: Long,
	val selfRequested: Boolean,
	val action: Int = BSODActions.WININIT
) : CustomPacketPayload {
	override fun type(): CustomPacketPayload.Type<TriggerExecutePayload> = TYPE

	companion object {
		val TYPE: CustomPacketPayload.Type<TriggerExecutePayload> = CustomPacketPayload.Type(BSOD.id("trigger_execute"))

		val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, TriggerExecutePayload> =
			object : StreamCodec<RegistryFriendlyByteBuf, TriggerExecutePayload> {
				override fun decode(buffer: RegistryFriendlyByteBuf): TriggerExecutePayload =
					TriggerExecutePayload(buffer.readVarLong(), buffer.readBoolean(), buffer.readVarInt())

				override fun encode(buffer: RegistryFriendlyByteBuf, value: TriggerExecutePayload) {
					buffer.writeVarLong(value.nonce)
					buffer.writeBoolean(value.selfRequested)
					buffer.writeVarInt(value.action)
				}
			}
	}
}
