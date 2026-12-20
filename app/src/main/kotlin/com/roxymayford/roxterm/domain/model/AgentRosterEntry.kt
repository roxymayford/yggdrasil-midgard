package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Varian palet warna untuk membedakan sesi sistem/cadangan atau sesi tambahan di ruangan 2D.
 */
@Serializable
enum class PaletteVariant {
    DEFAULT,
    CYBER_ENVY,
    CRIMSON_WRATH
}

/**
 * Serializer aman untuk [CharacterSkin] yang toleran terhadap perubahan atau nama skin lama di penyimpanan lokal.
 */
object CharacterSkinSerializer : KSerializer<CharacterSkin> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.roxymayford.roxterm.domain.model.CharacterSkin", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: CharacterSkin) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: Decoder): CharacterSkin {
        val normalized = decoder.decodeString().trim().uppercase()
        return when (normalized) {
            "SLOTH_BOT", "SLOTH" -> CharacterSkin.ENGINEER
            "GREED_BOT", "GREED" -> CharacterSkin.CYBORG
            "GLUTTONY_BOT", "GLUTTONY" -> CharacterSkin.GLUTTONY
            "WRATH_BOT", "WRATH" -> CharacterSkin.WRATH
            "ENVY_BOT", "ENVY" -> CharacterSkin.ENVY
            "LUST_BOT", "LUST" -> CharacterSkin.LUST
            "PRIDE_BOT", "PRIDE" -> CharacterSkin.PRIDE
            else -> CharacterSkin.entries.firstOrNull { it.name == normalized } ?: CharacterSkin.ENGINEER
        }
    }
}

/**
 * Entri persistensi lokal untuk satu agen/sesi `tmux` di ruangan game 2D beserta konfigurasi tampilannya.
 */
@Serializable
@Immutable
data class AgentRosterEntry(
    val sessionName: String,
    @Serializable(with = CharacterSkinSerializer::class)
    val assignedSkin: CharacterSkin = CharacterSkin.ENGINEER,
    val paletteVariant: PaletteVariant = PaletteVariant.DEFAULT,
    val isVisibleInRoom: Boolean = true,
    val isSessionMissing: Boolean = false,
    val lastSeenEpochSeconds: Long = 0L,
    val preferredSlotIndex: Int? = null,
    val workdir: String = "~"
) {
    init {
        require(sessionName.isNotBlank()) { "Nama sesi pada roster agen tidak boleh kosong." }
        require(lastSeenEpochSeconds >= 0L) { "Stempel waktu lastSeenEpochSeconds tidak boleh negatif." }
        require(preferredSlotIndex == null || preferredSlotIndex >= 0) {
            "Indeks slot bilik pilihan tidak boleh negatif."
        }
        require(!workdir.contains('\u0000')) { "Path direktori kerja tidak boleh mengandung byte NUL." }
    }
}
