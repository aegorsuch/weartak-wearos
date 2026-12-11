package com.aitech.weartak_civ.integration.plugin

import android.os.Bundle
import com.weartak.plugin.sdk.MainUiActionContract
import com.weartak.plugin.sdk.model.MainUiCardTypes
import com.weartak.plugin.sdk.model.PluginMainUiSchemaParcel
import com.weartak.plugin.sdk.validation.BundleContractValidator
import com.weartak.plugin.sdk.validation.ContractValidationResult
import com.weartak.plugin.sdk.validation.MainUiSchemaContractValidator
import java.util.Locale

internal data class HostedPluginMainUiCard(
    val cardId: String,
    val cardType: String,
    val title: String,
    val subtitle: String?,
    val action: HostedPluginMainUiAction? = null,
)

internal data class HostedPluginMainUiAction(
    val actionId: String,
    val actionLabel: String,
    val enabled: Boolean,
    val args: Bundle,
    val actionPresentation: String = MainUiActionContract.TEXT,
    val actionIcon: String? = null,
    val actionPlacement: String = MainUiActionContract.BODY,
    val actionGroup: String? = null,
    val showTitle: Boolean = true,
    val inlineSubtitle: Boolean = false,
)

internal sealed interface HostedPluginMainUiResult {
    data class Ready(val cards: List<HostedPluginMainUiCard>) : HostedPluginMainUiResult
    data object NotConnected : HostedPluginMainUiResult
    data object Unsupported : HostedPluginMainUiResult
    data class Failed(val message: String) : HostedPluginMainUiResult
}

internal object HostedPluginMainUiContract {
    private const val ACTION_CARD_TYPE = "ACTION"
    const val INLINE_SUBTITLE_CAPABILITY = "com.weartak.hostedUi.inlineActionSubtitle"
    const val INLINE_SUBTITLE = "inlineSubtitle"

    fun parse(schema: PluginMainUiSchemaParcel): List<HostedPluginMainUiCard> {
        val inlineSubtitles = schema.cards.map { card ->
            if (card.cardType.uppercase(Locale.ROOT) != ACTION_CARD_TYPE ||
                !card.content.containsKey(INLINE_SUBTITLE)
            ) {
                false
            } else {
                require(BundleContractValidator.validateContentBundle(card.content) is ContractValidationResult.Ok) {
                    "Invalid hosted UI action content"
                }
                @Suppress("DEPRECATION")
                val value = card.content.get(INLINE_SUBTITLE)
                require(value is Boolean) { "inlineSubtitle requires a Boolean" }
                value
            }
        }
        val sdkSchema = schema.copy(cards = schema.cards.map { card ->
            if (card.cardType.uppercase(Locale.ROOT) == ACTION_CARD_TYPE &&
                card.content.containsKey(INLINE_SUBTITLE)
            ) {
                card.copy(content = Bundle(card.content).apply { remove(INLINE_SUBTITLE) })
            } else {
                card
            }
        })
        val validated = when (
            val result = MainUiSchemaContractValidator.validate(sdkSchema)
        ) {
            is ContractValidationResult.Ok -> result.value
            is ContractValidationResult.Err -> throw IllegalArgumentException("Invalid hosted UI schema")
        }

        return validated.cards.mapIndexed { index, card ->
            val type = card.cardType.uppercase(Locale.ROOT)
            when (type) {
                MainUiCardTypes.STATUS, MainUiCardTypes.KEY_VALUE_LIST ->
                    HostedPluginMainUiCard(card.cardId, type, card.title, card.subtitle)
                ACTION_CARD_TYPE -> {
                    val action = parseAction(card.content).copy(inlineSubtitle = inlineSubtitles[index])
                    require(!action.inlineSubtitle || action.actionPresentation == MainUiActionContract.TEXT) {
                        "inlineSubtitle requires a text action"
                    }
                    require(action.args.keySet().none(::isSensitiveArgumentKey)) {
                        "Hosted UI action arguments cannot contain credentials"
                    }
                    HostedPluginMainUiCard(
                        cardId = card.cardId,
                        cardType = type,
                        title = card.title,
                        subtitle = card.subtitle,
                        action = action,
                    )
                }
                else -> throw IllegalArgumentException("Unsupported hosted UI card type")
            }
        }
    }

    private fun isSensitiveArgumentKey(key: String): Boolean {
        val normalized = key.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
        return listOf("token", "secret", "password", "credential", "apikey", "authorization")
            .any(normalized::contains)
    }

    private fun parseAction(content: Bundle): HostedPluginMainUiAction {
        return when (val result = MainUiActionContract.parseContent(content)) {
            is ContractValidationResult.Err ->
                throw IllegalArgumentException("Invalid hosted UI action content")
            is ContractValidationResult.Ok -> result.value.let {
                HostedPluginMainUiAction(
                    it.actionId, it.actionLabel, it.enabled, it.args,
                    it.actionPresentation, it.actionIcon, it.actionPlacement, it.actionGroup, it.showTitle,
                )
            }
        }
    }
}
