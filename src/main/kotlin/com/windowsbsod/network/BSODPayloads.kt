package com.windowsbsod.network

import com.windowsbsod.BSOD
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

private const val MAX_NAME_LENGTH = 16
object BSODActions {
	const val WININIT = 0
	const val WXY = 1
	const val MINESTOP = 2
	const val COUNT = 3
	fun isValid(action: Int): Boolean = action in 0 until COUNT
}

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
