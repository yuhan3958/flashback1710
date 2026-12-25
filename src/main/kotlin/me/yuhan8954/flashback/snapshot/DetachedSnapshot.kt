package me.yuhan8954.flashback.snapshot

import net.minecraft.nbt.NBTBase
import net.minecraft.nbt.NBTTagByteArray
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagIntArray
import net.minecraft.nbt.NBTTagList
import net.minecraft.nbt.NBTTagString

// Mod and ItemStack serializers can embed an existing compound by reference.
internal fun ReplaySnapshot.detached(copyChunks: Boolean = true): ReplaySnapshot {
    fun copyTag(tag: NBTTagCompound?) = tag?.copy() as NBTTagCompound?
    val inventory = player.inventory
    return copy(
        player = player.copy(inventory = inventory.copy(
            mainInventory = inventory.mainInventory.map(::copyTag),
            armorInventory = inventory.armorInventory.map(::copyTag),
        )),
        chunks = if (!copyChunks) chunks else chunks.map {
            it.copy(blockIds = it.blockIds.copyOf(), metadata = it.metadata.copyOf(), biomes = it.biomes.copyOf())
        },
        tileEntities = tileEntities.map { it.copy(nbt = it.nbt.copy() as NBTTagCompound) },
        entities = entities.map { it.copy(nbt = it.nbt.copy() as NBTTagCompound) },
    )
}

// Charge retained arrays and strings, with allowances for references, tags and collection overhead.
internal fun ReplaySnapshot.estimatedBytes(): Long = 1024L + player.profileName.length * 2L +
    chunks.sumOf { 160L + it.blockIds.size * 4L + it.metadata.size + it.biomes.size } +
    tileEntities.sumOf { 64L + it.nbt.weight() } +
    entities.sumOf {
        256L + 2L * (it.entityClass.length + (it.entityType?.length ?: 0) +
            (it.playerProfileName?.length ?: 0) + (it.playerProfileId?.length ?: 0)) + it.nbt.weight()
    } + (player.inventory.mainInventory + player.inventory.armorInventory).sumOf { 8L + (it?.weight() ?: 0L) }

private fun NBTBase.weight(): Long = when (this) {
    is NBTTagCompound -> 160L + func_150296_c().sumOf { 128L + it.length * 2L + getTag(it).weight() }
    is NBTTagList -> {
        val list = copy() as NBTTagList
        80L + (tagCount() - 1 downTo 0).sumOf { 8L + list.removeTag(it).weight() }
    }
    is NBTTagString -> 80L + func_150285_a_().length * 2L
    is NBTTagByteArray -> 48L + func_150292_c().size
    is NBTTagIntArray -> 48L + func_150302_c().size * 4L
    else -> 32L
}
