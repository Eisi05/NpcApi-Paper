package de.eisi05.npc.api.objects;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Multimaps;
import com.google.common.reflect.TypeToken;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import de.eisi05.npc.api.NpcApi;
import de.eisi05.npc.api.ai.Goal;
import de.eisi05.npc.api.enums.NpcVisibility;
import de.eisi05.npc.api.enums.SkinParts;
import de.eisi05.npc.api.listeners.BedrockConnectionListener;
import de.eisi05.npc.api.manager.NpcCombatManager;
import de.eisi05.npc.api.manager.NpcManager;
import de.eisi05.npc.api.manager.NpcVisibilityManager;
import de.eisi05.npc.api.manager.TeamManager;
import de.eisi05.npc.api.movement.MovementReplayer;
import de.eisi05.npc.api.scheduler.PluginTask;
import de.eisi05.npc.api.scheduler.SchedulerProvider;
import de.eisi05.npc.api.scheduler.tasks.Tasks;
import de.eisi05.npc.api.utils.*;
import de.eisi05.npc.api.utils.serialize.ItemSerializer;
import de.eisi05.npc.api.wrapper.enums.ChatFormat;
import de.eisi05.npc.api.wrapper.objects.WrappedEntitySnapshot;
import de.eisi05.npc.api.wrapper.packets.SetEntityDataPacket;
import de.eisi05.npc.api.wrapper.packets.SetPlayerTeamPacket;
import net.kyori.adventure.text.serializer.json.JSONComponentSerializer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.craftbukkit.scoreboard.CraftScoreboard;
import org.bukkit.craftbukkit.util.CraftChatMessage;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Represents a configurable option for an NPC. Each option has a path, a default value, serialization/deserialization logic, and a function to generate a
 * network packet for applying the option.
 *
 * @param <T> The type of the option's value in its usable form.
 * @param <S> The type of the option's value in its serialized form.
 */
public class NpcOption<T, S extends Serializable>
{
    /**
     * NPC option to determine if the NPC should use the skin of the viewing player. If true, the NPC's skin will be dynamically set to the skin of the player
     * looking at it.
     */
    public static final NpcOption<Boolean, Boolean> USE_PLAYER_SKIN = new NpcOption<>("use-player-skin", () -> false,
            aBoolean -> aBoolean, aBoolean -> aBoolean, aBoolean -> aBoolean,
            (skin, npc, player) ->
            {
                if(!skin || !npc.serverPlayer.equals(npc.entity))
                    return null;

                ServerPlayer serverPlayer = ((CraftPlayer) player).getHandle();
                ServerPlayer npcServerPlayer = npc.serverPlayer;

                if(!Versions.isCurrentVersionSmallerThan(Versions.V1_21_9))
                {
                    var textureProperties = ((PropertyMap) Reflections.getField(serverPlayer.getGameProfile(), "properties")
                            .get()).get("textures").iterator();

                    var npcTextureProperties = ((PropertyMap) Reflections.getField(npcServerPlayer.getGameProfile(), "properties")
                            .get()).get("textures").iterator();

                    Property property = textureProperties.hasNext() ? textureProperties.next() : null;
                    Property npcProperty = npcTextureProperties.hasNext() ? npcTextureProperties.next() : null;

                    if((property == null && npcProperty == null) || (property != null && npcProperty != null &&
                            Reflections.getField(property, "value").get().equals(Reflections.getField(npcProperty, "value").get())))
                        return null;

                    PropertyMap propertyMap = new PropertyMap(Multimaps.forMap(property == null ? Map.of() : Map.of("textures", property)));
                    GameProfile profile = new GameProfile(npc.getUUID(), "NPC" + npc.getUUID().toString().substring(0, 13), propertyMap);

                    Location location = npc.getLocation();
                    MinecraftServer server = ((CraftServer) Bukkit.getServer()).getServer();
                    ServerLevel level = ((CraftWorld) location.getWorld()).getHandle();
                    int id = npc.serverPlayer.getId();
                    npc.serverPlayer = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
                    npc.serverPlayer.setId(id);
                    Var.moveEntity(npc.serverPlayer, location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
                    npc.serverPlayer.connection = new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), npc.serverPlayer,
                            CommonListenerCookie.createInitial(profile, true));
                    npc.serverPlayer.listName = CraftChatMessage.fromJSON(JSONComponentSerializer.json().serialize(npc.getName()));
                    npc.serverPlayer.passengers = ImmutableList.of((Display.TextDisplay) npc.getNameTag().getDisplay());
                    return null;
                }

                PropertyMap playerProperty = (PropertyMap) Reflections.invokeMethod(serverPlayer.getGameProfile(), "getProperties").get();
                PropertyMap npcProperty = (PropertyMap) Reflections.invokeMethod(npcServerPlayer.getGameProfile(), "getProperties").get();

                var textureProperties = playerProperty.get("textures").iterator();
                npcProperty.removeAll("textures");

                if(!textureProperties.hasNext())
                    return null;

                var textureProperty = textureProperties.next();
                npcProperty.put("textures", textureProperty);
                return null;
            }).loadBefore(!Versions.isCurrentVersionSmallerThan(Versions.V1_21_9));

    /**
     * NPC option to set a specific skin using a value and signature. This is ignored if {@link #USE_PLAYER_SKIN} is true.
     */
    public static final NpcOption<NpcSkin, SkinData> SKIN = new NpcOption<NpcSkin, SkinData>("skin", () -> null,
            skin -> skin, skin -> skin, skin -> skin instanceof Skin skin1 ? NpcSkin.of(skin1) : (NpcSkin) skin,
            (skinData, npc, player) ->
            {
                if(npc.getOption(USE_PLAYER_SKIN, player) || skinData == null || !npc.serverPlayer.equals(npc.entity))
                    return null;

                Skin skin = skinData.getSkin(player, npc);
                ServerPlayer npcServerPlayer = (ServerPlayer) npc.getServerPlayer();
                if(!Versions.isCurrentVersionSmallerThan(Versions.V1_21_9))
                {
                    var npcTextureProperties = ((PropertyMap) Reflections.getField(npcServerPlayer.getGameProfile(), "properties")
                            .get()).get("textures").iterator();

                    Property npcProperty = npcTextureProperties.hasNext() ? npcTextureProperties.next() : null;
                    if(skin != null && npcProperty != null && skin.value().equals(Reflections.getField(npcProperty, "value").get()))
                        return null;

                    PropertyMap propertyMap = new PropertyMap(
                            Multimaps.forMap(skin == null ? Map.of() : Map.of("textures", new Property("textures", skin.value(), skin.signature()))));
                    GameProfile profile = new GameProfile(npc.getUUID(), "NPC" + npc.getUUID().toString().substring(0, 13), propertyMap);

                    Location location = npc.getLocation();
                    MinecraftServer server = ((CraftServer) Bukkit.getServer()).getServer();
                    ServerLevel level = ((CraftWorld) location.getWorld()).getHandle();
                    int id = npc.serverPlayer.getId();
                    npc.serverPlayer = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
                    npc.serverPlayer.setId(id);
                    Var.moveEntity(npc.serverPlayer, location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
                    npc.serverPlayer.connection = new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), npc.serverPlayer,
                            CommonListenerCookie.createInitial(profile, true));
                    npc.serverPlayer.listName = CraftChatMessage.fromJSON(JSONComponentSerializer.json().serialize(npc.getName()));
                    npc.serverPlayer.passengers = ImmutableList.of((Display.TextDisplay) npc.getNameTag().getDisplay());
                    return null;
                }

                PropertyMap properties = (PropertyMap) Reflections.invokeMethod(npcServerPlayer.getGameProfile(), "getProperties").get();
                properties.removeAll("textures");

                if(skin == null)
                    return null;

                properties.put("textures", new Property("textures", skin.value(), skin.signature()));
                return null;
            }).loadBefore(!Versions.isCurrentVersionSmallerThan(Versions.V1_21_9)).type(NpcSkin.class);

    /**
     * NPC option to control whether the NPC is shown in the player tab list. If false, the NPC will be removed from the tab list for the viewing player after a
     * short delay.
     */
    public static final NpcOption<Boolean, Boolean> SHOW_TAB_LIST = new NpcOption<>("show-tab-list",  () ->true,
            aBoolean -> aBoolean, aBoolean -> aBoolean, aBoolean -> aBoolean,
            (show, npc, player) ->
            {
                if(!show || !npc.name.isStatic())
                {
                    boolean bedrock = BedrockConnectionListener.isBedrockPlayer(player);
                    long firstRemoval = bedrock ? 50L : 1L;
                    long secondRemoval = bedrock ? 200L : 50L;
                    
                    SchedulerProvider.get().runLaterForEntity(player, () ->
                    {
                        if(npc.getUUID() != null)
                            ((CraftPlayer) player).getHandle().connection.send(new ClientboundPlayerInfoRemovePacket(List.of(npc.getUUID())));
                    }, firstRemoval);
                    SchedulerProvider.get().runLaterForEntity(player, () ->
                    {
                        if(npc.getUUID() != null)
                            ((CraftPlayer) player).getHandle().connection.send(new ClientboundPlayerInfoRemovePacket(List.of(npc.getUUID())));
                    }, secondRemoval);
                }
                return new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, (ServerPlayer) npc.getServerPlayer());
            }).loadBefore(true);

    /**
     * NPC option to set the simulated latency (ping) of the NPC in the tab list.
     */
    public static final NpcOption<Integer, Integer> LATENCY = new NpcOption<>("latency", () -> 0,
            aInteger -> aInteger, aInteger -> aInteger, aInteger -> aInteger,
            (latency, npc, player) ->
            {
                ServerPlayer npcServerPlayer = (ServerPlayer) npc.getServerPlayer();

                CommonListenerCookie commonListenerCookie;
                if(Versions.isCurrentVersionSmallerThan(Versions.V1_21_7))
                    commonListenerCookie = Reflections.tryFindConstructor(CommonListenerCookie.class,
                            npcServerPlayer.getGameProfile(), latency, ClientInformation.createDefault(), true).orElseThrow();
                else
                {
                    try
                    {
                        commonListenerCookie = Reflections.tryFindConstructor(CommonListenerCookie.class,
                                npcServerPlayer.getGameProfile(), latency, ClientInformation.createDefault(), true, null,
                                new HashSet<>(), Reflections.getInstance("io.papermc.paper.util.KeepAlive").orElseThrow()).orElseThrow();
                    }
                    catch(Exception e)
                    {
                        commonListenerCookie = Reflections.tryFindConstructor(CommonListenerCookie.class,
                                npcServerPlayer.getGameProfile(), latency, ClientInformation.createDefault(), true, null, new HashSet<>()).orElseThrow();
                    }
                }

                npcServerPlayer.connection = new ServerGamePacketListenerImpl(((CraftServer) Bukkit.getServer()).getServer(),
                        new Connection(PacketFlow.SERVERBOUND), npcServerPlayer, commonListenerCookie);

                return new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY, npcServerPlayer);
            }).type(TypeToken.of(Integer.class).getType());

    /**
     * NPC option to control the visibility of the NPC's nametag.
     */
    public static final NpcOption<Boolean, Boolean> HIDE_NAMETAG = new NpcOption<>("hide-nametag", () -> false,
            aBoolean -> aBoolean, aBoolean -> aBoolean, aBoolean -> aBoolean,
            (hide, npc, player) ->
            {
                if(!hide)
                    return null;

                return new ClientboundRemoveEntitiesPacket(((Entity) npc.getNameTag().getDisplay()).getId());
            });
    /**
     * NPC option to set the equipment worn by the NPC (armor, items in hand). The map uses {@link EquipmentSlot} as keys and {@link ItemStack} as values.
     * Serialized form uses item base64 strings.
     */
    public static final NpcOption<Map<EquipmentSlot, ItemStack>, HashMap<EquipmentSlot, ?>> EQUIPMENT = new NpcOption<Map<EquipmentSlot, ItemStack>, HashMap<EquipmentSlot, ?>>("equipment",
            HashMap::new, HashMap::new, HashMap::new,
            serializedMap ->
            {
                HashMap<EquipmentSlot, ItemStack> map = new HashMap<>();
                serializedMap.forEach((slot, object) ->
                {
                    if(object == null)
                        return;

                    if(object instanceof ItemStack)
                    {
                        map.put(slot, (ItemStack) object);
                        return;
                    }

                    if(!(object instanceof String string) || string.isEmpty())
                        return;

                    ItemStack item = ItemSerializer.itemStackFromBase64(string);
                    if(item == null)
                        return;
                    map.put(slot, item);
                });
                return map;
            },
            (map, npc, player) ->
            {
                if(map.isEmpty())
                    return null;

                List<com.mojang.datafixers.util.Pair<net.minecraft.world.entity.EquipmentSlot, net.minecraft.world.item.ItemStack>> list = new ArrayList<>();

                map.forEach((slot, item) -> list.add(
                        new com.mojang.datafixers.util.Pair<>(net.minecraft.world.entity.EquipmentSlot.values()[slot.ordinal()],
                                CraftItemStack.asNMSCopy(item))));

                return new ClientboundSetEquipmentPacket(npc.entity.getId(), list);
            }).type(new TypeToken<HashMap<EquipmentSlot, ItemStack>>(){}.getType());
    /**
     * NPC option to control which parts of the NPC's skin are visible (e.g., hat, jacket). For a full list look at {@link SkinParts}.
     */
    public static final NpcOption<SkinParts[], SkinParts[]> SKIN_PARTS = new NpcOption<>("skin-parts", SkinParts::values,
            skinParts -> skinParts, skinParts -> skinParts, skinParts -> skinParts,
            (skinParts, npc, player) ->
            {
                ServerPlayer npcServerPlayer = (ServerPlayer) npc.getServerPlayer();
                SynchedEntityData data = npcServerPlayer.getEntityData();
                data.set(EntityDataSerializers.BYTE.createAccessor(Versions.isCurrentVersionSmallerThan(Versions.V1_21_9) ? 17 : 16),
                        (byte) Arrays.stream(skinParts).mapToInt(SkinParts::getValue).sum());
                return (Packet<?>) SetEntityDataPacket.create(npcServerPlayer.getId(), data);
            }).type(SkinParts[].class);
    /**
     * NPC option to make the NPC look at the player if they are within a certain distance. The value is the maximum distance in blocks. A value of 0 or less
     * disables this. The actual looking logic is handled by {@link Tasks}.
     */
    public static final NpcOption<Double, Double> LOOK_AT_PLAYER = new NpcOption<>("look-at-player", () -> 0.0,
            distance -> distance, distance -> distance, distance -> distance,
            (distance, npc, player) -> null)
            .type(TypeToken.of(Double.class).getType());

    /**
     * NPC option to control visibility with three states: fully visible, transparent, or invisible.
     * <p>
     * <b>Important Notes:</b>
     * <ul>
     *   <li>When TRANSPARENT is enabled, it affects other team-based options (COLLISION, GLOWING) by forcing them
     *   to use the same transparent team naming convention</li>
     * </ul>
     * <p>
     */
    @SuppressWarnings("unchecked")
    public static final NpcOption<NpcVisibility, NpcVisibility> VISIBILITY = new NpcOption<>("visibility", () -> NpcVisibility.FULLY_VISIBLE,
            visibility -> visibility, visibility -> visibility, visibility -> visibility,
            (visibility, npc, player) ->
            {
                String teamName = "trans-" + player.getEntityId();
                PlayerTeam playerTeam = ((CraftScoreboard) player.getScoreboard()).getHandle().getPlayersTeam(player.getScoreboardEntryName());

                boolean modified = TeamManager.exists(player, teamName) || playerTeam != null;
                PlayerTeam wrappedPlayerTeam = playerTeam != null ? playerTeam : (PlayerTeam) TeamManager.create(player, teamName);
                if(!wrappedPlayerTeam.canSeeFriendlyInvisibles())
                    wrappedPlayerTeam.setSeeFriendlyInvisibles(true);

                var teamPacket = (Packet<? super ClientGamePacketListener>) SetPlayerTeamPacket.createAddOrModifyPacket(wrappedPlayerTeam, !modified);

                SynchedEntityData entityData = npc.entity.getEntityData();
                EntityDataAccessor<Byte> accessor = EntityDataSerializers.BYTE.createAccessor(0);
                Byte value = entityData.get(accessor);
                byte flags = value == null ? 0 : value;

                byte modifier = 0x20;

                List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>(List.of(teamPacket));

                var removeNpc = (Packet<? super ClientGamePacketListener>) SetPlayerTeamPacket.createPlayerPacket(wrappedPlayerTeam, npc.getGameProfileName(),
                        ClientboundSetPlayerTeamPacket.Action.REMOVE);

                if(wrappedPlayerTeam.getPlayers().remove(npc.getGameProfileName()))
                    packets.add(removeNpc);

                if(visibility == NpcVisibility.FULLY_VISIBLE)
                {
                    entityData.set(accessor, (byte) (flags & ~modifier));
                    packets.add((Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(npc.entity.getId(), entityData));
                    return new ClientboundBundlePacket(packets);
                }

                entityData.set(accessor, (byte) (flags | modifier));

                if(visibility == NpcVisibility.INVISIBLE)
                {
                    packets.add((Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(npc.entity.getId(), entityData));
                    return new ClientboundBundlePacket(packets);
                }

                wrappedPlayerTeam.getPlayers().add(npc.getGameProfileName());
                var addNpc = (Packet<? super ClientGamePacketListener>) SetPlayerTeamPacket.createPlayerPacket(wrappedPlayerTeam, npc.getGameProfileName(),
                        ClientboundSetPlayerTeamPacket.Action.ADD);
                var addPlayer = (Packet<? super ClientGamePacketListener>) SetPlayerTeamPacket.createPlayerPacket(wrappedPlayerTeam,
                        player.getScoreboardEntryName(), ClientboundSetPlayerTeamPacket.Action.ADD);

                return new ClientboundBundlePacket(
                        List.of(teamPacket, (Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(npc.entity.getId(), entityData), addNpc, addPlayer));
            }).type(NpcVisibility.class);

    /**
     * NPC option to make the NPC glow with a specific color. If null, the glowing effect is removed.
     * <p>
     * <b>Important Notes:</b>
     * <ul>
     *   <li>If TRANSPARENT is enabled, this option will change glowing for all npc with TRANSPARENT enabled</li>
     * </ul>
     * </p>
     */
    @SuppressWarnings("unchecked")
    public static final NpcOption<ChatFormat, ChatFormat> GLOWING = new NpcOption<ChatFormat, ChatFormat>("glowing", () -> null,
            color -> color, color -> color, color -> color,
            (color, npc, player) ->
            {
                SynchedEntityData entityData = npc.entity.getEntityData();
                EntityDataAccessor<Byte> accessor = EntityDataSerializers.BYTE.createAccessor(0);

                Byte value = entityData.get(accessor);
                byte flags = value == null ? 0 : value;

                byte modifier = 0x40;

                boolean glowing = color != null;
                if(!glowing)
                {
                    entityData.set(accessor, (byte) (flags & ~modifier));
                    color = ChatFormat.WHITE;
                }

                var teamPair = getTeam(player, npc);
                PlayerTeam team = teamPair.getKey();
                if(Versions.isCurrentVersionSmallerThan(Versions.V26_2))
                    team.setColor(ChatFormatting.getByCode(color.getColorCode()));
                else
                    Reflections.invokeMethod(team, "setColor", Optional.of(
                            SetPlayerTeamPacket.getTeamColor(ChatFormatting.getByCode(color.getColorCode()))));

                var teamPacket = SetPlayerTeamPacket.createAddOrModifyPacket(team, !teamPair.getValue());

                if(glowing)
                    entityData.set(accessor, (byte) (flags | modifier));

                return new ClientboundBundlePacket(List.of((Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>) teamPacket,
                        (Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>) SetEntityDataPacket.create(npc.entity.getId(),
                                entityData)));
            }).type(ChatFormat.class);

    /**
     * NPC option to control collision behavior between players and NPCs. When enabled, players can push and collide with NPCs. When disabled, players pass
     * through NPCs without collision.
     * <p>
     * <b>Important Notes:</b>
     * <ul>
     *   <li>If TRANSPARENT is enabled, this option will change collisions for all npc with TRANSPARENT enabled</li>
     * </ul>
     * <p>
     */
    @SuppressWarnings("unchecked")
    public static final NpcOption<Boolean, Boolean> COLLISION = new NpcOption<>("collision", () -> true,
            aBoolean -> aBoolean, aBoolean -> aBoolean, aBoolean -> aBoolean,
            (collision, npc, player) ->
            {
                var teamPair = getTeam(player, npc);
                PlayerTeam team = teamPair.getKey();
                team.setCollisionRule(collision ? Team.CollisionRule.ALWAYS : Team.CollisionRule.NEVER);
                return new ClientboundBundlePacket(List.of((Packet<? super ClientGamePacketListener>)
                        SetPlayerTeamPacket.createAddOrModifyPacket(team, !teamPair.getValue())));
            });

    /**
     * NPC option to set the pose of the NPC (e.g., standing, sleeping, swimming). For a full list look at {@link Pose}.
     */
    @SuppressWarnings("unchecked")
    public static final NpcOption<Pose, Pose> POSE = new NpcOption<>("pose", () -> Pose.STANDING,
            pose -> pose, pose -> pose, pose -> pose,
            (pose, npc, player) ->
            {
                net.minecraft.world.entity.Pose nmsPose = net.minecraft.world.entity.Pose.values()[pose.ordinal()];

                if(nmsPose == null)
                    throw new RuntimeException("Pose (" + pose.name() + ") not found");

                npc.entity.setPose(nmsPose);

                SynchedEntityData data = npc.entity.getEntityData();
                data.set(EntityDataSerializers.POSE.createAccessor(6), nmsPose);

                EntityDataAccessor<Byte> accessor = EntityDataSerializers.BYTE.createAccessor(0);
                Byte value = data.get(accessor);
                byte flags = value == null ? 0 : value;

                Packet<? super ClientGamePacketListener> packet = null;
                if(pose == Pose.FALL_FLYING)
                {
                    data.set(accessor, (byte) (flags | 0x80));
                    packet = new ClientboundMoveEntityPacket.Rot(npc.entity.getId(), (byte) (npc.getLocation().getYaw() * 256 / 360),
                            (byte) 0, npc.entity.onGround());
                }
                else if(pose == Pose.SWIMMING)
                    data.set(accessor, (byte) (flags | 0x10));
                else
                    data.set(accessor, (byte) (flags & ~(0x80 | 0x10)));

                if(npc.entity.getBukkitEntity().getType() != org.bukkit.entity.EntityType.ITEM_DISPLAY &&
                        npc.entity.getBukkitEntity().getType() != org.bukkit.entity.EntityType.BLOCK_DISPLAY)
                {
                    Byte handValue = data.get(EntityDataSerializers.BYTE.createAccessor(8));
                    byte handFlag = handValue == null ? 0 : handValue;
                    if(pose == Pose.SPIN_ATTACK)
                    {
                        data.set(EntityDataSerializers.BYTE.createAccessor(8), (byte) (handFlag | 0x04));
                        packet = new ClientboundMoveEntityPacket.Rot(npc.entity.getId(), (byte) (npc.getLocation().getYaw() * 256 / 360),
                                (byte) -90, npc.entity.onGround());
                    }
                    else
                        data.set(EntityDataSerializers.BYTE.createAccessor(8), (byte) (handFlag & ~0x04));
                }

                if(pose == Pose.SLEEPING && !MovementReplayer.isReplaying(npc))
                {
                    final Location startLocation = npc.getLocation().clone();
                    final float startYaw = startLocation.getYaw();

                    PluginTask[] taskHolder = new PluginTask[1];
                    taskHolder[0] = SchedulerProvider.get().runTimerForEntity(player, new Runnable()
                    {
                        int counter = 255;

                        @Override
                        public void run()
                        {
                            startLocation.setYaw((startYaw + counter) % 360);
                            npc.updateLocationForPlayer(startLocation, player);
                            if(counter >= 360)
                            {
                                if(taskHolder[0] != null)
                                    taskHolder[0].cancel();
                                return;
                            }
                            counter += 35;
                        }
                    }, 20, 5);
                }
                else if(!MovementReplayer.isReplaying(npc))
                    SchedulerProvider.get().runLaterForEntity(player, () -> npc.updateLocationForPlayer(npc.getLocation(), player), 1);

                Map<String, Integer> playerEntities = npc.toDeleteEntities.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>());
                Integer oldId = playerEntities.remove("sit");
                if(pose == Pose.SITTING)
                {
                    Display.TextDisplay textDisplay = new Display.TextDisplay(
                            Versions.isCurrentVersionSmallerThan(Versions.V26_2) ?
                                    EntityType.TEXT_DISPLAY : Reflections.getStaticField("net.minecraft.world.entity.EntityTypes", "TEXT_DISPLAY"),
                            npc.entity.level());

                    Var.moveEntity(textDisplay, npc.getLocation().getX(), npc.getLocation().getY(), npc.getLocation().getZ(), npc.getLocation().getYaw(), npc.getLocation().getPitch());
                    playerEntities.put("sit", textDisplay.getId());

                    Packet<? super ClientGamePacketListener> addEntityPacket =
                            Versions.isCurrentVersionSmallerThan(Versions.V1_21) ?
                                    (Packet<? super ClientGamePacketListener>) Reflections.invokeMethod(textDisplay, Var.obfuscated ? "dl" : "getAddEntityPacket").get() :
                                    textDisplay.getAddEntityPacket(Var.getServerEntity(textDisplay, npc.serverPlayer.level()));

                    SynchedEntityData entityData = textDisplay.getEntityData();
                    entityData.set(accessor, (byte) (flags | 0x20));
                    Packet<? super ClientGamePacketListener> entityDataPacket = (Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(
                            textDisplay.getId(), entityData);

                    textDisplay.passengers = ImmutableList.of(npc.entity);

                    ClientboundSetPassengersPacket passengerPacket = new ClientboundSetPassengersPacket(textDisplay);
                    ClientboundRotateHeadPacket rotateHeadPacket = new ClientboundRotateHeadPacket(npc.entity, (byte) (npc.getLocation().getYaw() * 256 / 360));

                    if(oldId == null)
                        return new ClientboundBundlePacket(List.of(addEntityPacket, entityDataPacket, passengerPacket, rotateHeadPacket));

                    return new ClientboundBundlePacket(List.of(new ClientboundRemoveEntitiesPacket(oldId),
                            addEntityPacket, entityDataPacket, passengerPacket, rotateHeadPacket));
                }
                else
                {
                    if(oldId == null)
                        return packet == null ? SetEntityDataPacket.create(npc.entity.getId(), data) :
                                new ClientboundBundlePacket(
                                        List.of((Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(npc.entity.getId(), data), packet));

                    return packet == null ? new ClientboundBundlePacket(List.of(new ClientboundRemoveEntitiesPacket(oldId),
                            (Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(npc.entity.getId(), data)))
                            : new ClientboundBundlePacket(List.of(new ClientboundRemoveEntitiesPacket(oldId),
                            (Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(npc.entity.getId(), data), packet));
                }
            }).type(Pose.class);

    /**
     * NPC option to set the scale (size) of the NPC. A value of 1.0 is normal size. Requires Minecraft 1.20.6 or newer.
     */
    public static final NpcOption<Double, Double> SCALE = new NpcOption<>("scale", () -> 1.0,
            scale -> scale, scale -> scale, scale -> scale,
            (scale, npc, player) ->
            {
                if(npc.entity.getBukkitEntity().getType() == org.bukkit.entity.EntityType.ITEM_DISPLAY ||
                        npc.entity.getBukkitEntity().getType() == org.bukkit.entity.EntityType.BLOCK_DISPLAY)
                    return null;

                ServerPlayer npcServerPlayer = (ServerPlayer) npc.getServerPlayer();

                AttributeInstance instance = npcServerPlayer.getAttribute(Attributes.SCALE);
                instance.setBaseValue(scale);

                return new ClientboundUpdateAttributesPacket(npc.entity.getId(), List.of(instance));
            }).type(TypeToken.of(Double.class).getType());

    /**
     * NPC option to control the position of the NPC in the TAB list.
     * <p>
     * Only works on versions older than 1.21.2. On 1.21.2 and newer, this option has no effect.
     * </p>
     */
    public static final NpcOption<Integer, Integer> LIST_ORDER = new NpcOption<>("list-order", () -> 0,
            aInt -> aInt, aInt -> aInt, aInt -> aInt,
            (order, npc, player) ->
            {
                if(!Versions.isCurrentVersionSmallerThan(Versions.V1_21_2))
                    return null;

                ((ServerPlayer) npc.getServerPlayer()).listOrder = order;

                return new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LIST_ORDER,
                        (ServerPlayer) npc.getServerPlayer());
            }).since(Versions.V1_21_2).type(TypeToken.of(Integer.class).getType());

    /**
     * NPC option to control if the NPC is enabled (visible and interactable). If false, a "DISABLED" marker may be shown. This is an internal option, typically
     * not directly set by users but controlled by {@link NPC#setEnabled(boolean)}.
     */
    static final NpcOption<Boolean, Boolean> ENABLED = new NpcOption<>("enabled", () -> false,
            aBoolean -> aBoolean, aBoolean -> aBoolean, aBoolean -> aBoolean,
            (enabled, npc, player) -> null);

    @SuppressWarnings("unchecked")
    public static final NpcOption<WrappedEntitySnapshot, WrappedEntitySnapshot> ENTITY = new NpcOption<>("entity",
            () -> new WrappedEntitySnapshot(org.bukkit.entity.EntityType.PLAYER),
            wrappedEntitySnapshot -> wrappedEntitySnapshot,
            wrappedEntitySnapshot -> wrappedEntitySnapshot,
            wrappedEntitySnapshot -> wrappedEntitySnapshot,
            (wrappedEntitySnapshot, npc, player) ->
            {
                Entity entity;
                synchronized(npc.entityLock)
                {
                    if(wrappedEntitySnapshot.getType() == org.bukkit.entity.EntityType.PLAYER || wrappedEntitySnapshot.getType().name().equals("MANNEQUIN") ||
                            wrappedEntitySnapshot.getType() == org.bukkit.entity.EntityType.UNKNOWN)
                        entity = npc.serverPlayer;
                    else if(wrappedEntitySnapshot.getType() != npc.entity.getBukkitEntity().getType() ||
                            !npc.data.equals(wrappedEntitySnapshot.getData().toString()))
                    {
                        entity = wrappedEntitySnapshot.create(player.getWorld(), npc);
                        npc.defaultBoundingBoxEntity = entity.getBoundingBox();
                        Var.moveEntity(entity, npc.getLocation().getX(), npc.getLocation().getY(), npc.getLocation().getZ(), npc.getLocation().getYaw(),
                                npc.getLocation().getPitch());
                        npc.toDeleteEntities.computeIfAbsent(player.getUniqueId(), k -> new java.util.concurrent.ConcurrentHashMap<>()).put("entity", entity.getId());
                    }
                    else
                        entity = npc.entity;

                    npc.entity = entity;
                }

                double npcScale = npc.getOption(NpcOption.SCALE, player);

                Location location = npc.getLocation();
                if(npc.getOption(NpcOption.POSE) == Pose.SITTING)
                    location = location.clone().subtract(0, npcScale * (((AABB) npc.getDefaultBoundingBox()).getYsize() / 3D), 0);
                Var.moveEntity(entity, location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());

                Var.moveEntity((Entity) npc.getNameTag().getDisplay(), location.getX(),
                        location.getY() + 0.25 + npc.getNpcName().getDisplayOptions().getHeight(), location.getZ(), 0f, 0f);

                npc.entity = entity;
                if(entity instanceof EnderDragon dragon)
                    Arrays.stream(dragon.getSubEntities()).forEach(part -> NpcManager.addID(part.getId(), npc));

                NpcManager.addID(npc.entity.getId(), npc);

                List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();

                packets.add(new ClientboundRemoveEntitiesPacket(npc.serverPlayer.getId()));
                packets.add(new ClientboundRemoveEntitiesPacket(npc.entity.getId()));

                if(Versions.isCurrentVersionSmallerThan(Versions.V1_21))
                    packets.add((Packet<? super ClientGamePacketListener>) Reflections.invokeMethod(entity, Var.obfuscated ? "dl" : "getAddEntityPacket").get());
                else
                    packets.add(entity.getAddEntityPacket(Var.getServerEntity(entity, Var.getServerLevel(npc.serverPlayer))));

                var teamPair = getTeam(player, npc);
                PlayerTeam team = teamPair.getKey();
                if(team.getNameTagVisibility() != Team.Visibility.NEVER)
                    team.setNameTagVisibility(Team.Visibility.NEVER);

                if(!team.getName().startsWith("trans"))
                    team.getPlayers().add(npc.getGameProfileName());
                else if(TeamManager.exists(player, npc.getGameProfileName()))
                    ((PlayerTeam) TeamManager.create(player, npc.getGameProfileName())).getPlayers().remove(npc.getGameProfileName());

                packets.add((Packet<? super ClientGamePacketListener>) SetPlayerTeamPacket.createAddOrModifyPacket(team, !teamPair.getValue()));
                packets.add((Packet<? super ClientGamePacketListener>) SetPlayerTeamPacket.createPlayerPacket(team, npc.getGameProfileName(),
                        ClientboundSetPlayerTeamPacket.Action.ADD));
                packets.add((Packet<? super ClientGamePacketListener>) SetPlayerTeamPacket.createPlayerPacket(team,
                        npc.entity.getBukkitEntity().getUniqueId().toString(), ClientboundSetPlayerTeamPacket.Action.ADD));

                SynchedEntityData data = entity.getEntityData();

                data.set(EntityDataSerializers.BYTE.createAccessor(0),
                        (byte) (Var.nbtToEntityFlags(wrappedEntitySnapshot.getData()) | Var.extractFlagsFromBukkit(entity.getBukkitEntity())));
                data.set(EntityDataSerializers.OPTIONAL_COMPONENT.createAccessor(2), Optional.of(Component.literal("NPC")));
                data.set(EntityDataSerializers.BOOLEAN.createAccessor(3), false);

                List<Entity> passengers = new ArrayList<>();
                if(entity.getBukkitEntity() instanceof org.bukkit.entity.Display display)
                {
                    Transformation transformation = display.getTransformation();
                    Vector3f translation = transformation.getTranslation();
                    Vector3f scale = transformation.getScale();

                    if(!display.getPersistentDataContainer().has(NpcApi.displayKey, PersistentDataType.LIST.floats()))
                        display.getPersistentDataContainer().set(NpcApi.displayKey, PersistentDataType.LIST.floats(),
                                Arrays.asList(scale.x, scale.y, scale.z, translation.x, translation.y, translation.z));
                    else
                    {
                        var displayData = display.getPersistentDataContainer().get(NpcApi.displayKey, PersistentDataType.LIST.floats());
                        scale.set(displayData.get(0), displayData.get(1), displayData.get(2));
                        translation.set(displayData.get(3), displayData.get(4), displayData.get(5));
                    }

                    scale.mul((float) npcScale);

                    if(display instanceof BlockDisplay)
                        data.set(EntityDataSerializers.VECTOR3.createAccessor(11),
                                new Vector3f(translation.x - (0.5f * scale.y), translation.y, translation.z - (0.5f * scale.y)));
                    else
                        data.set(EntityDataSerializers.VECTOR3.createAccessor(11),
                                new Vector3f(translation.x, translation.y + (0.5f * scale.y), translation.z));

                    data.set(EntityDataSerializers.VECTOR3.createAccessor(12), scale);

                    packets.add((Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(entity.getId(), data));

                    Interaction interaction = new Interaction(Versions.isCurrentVersionSmallerThan(Versions.V26_2) ?
                            EntityType.INTERACTION : Reflections.getStaticField("net.minecraft.world.entity.EntityTypes", "INTERACTION"),
                            Var.getServerLevel(npc.serverPlayer));
                    Var.moveEntity(interaction, npc.getLocation().getX(), npc.getLocation().getY(), npc.getLocation().getZ(), npc.getLocation().getYaw(), npc.getLocation().getPitch());
                    float width = Math.max(scale.x, scale.z);
                    float height = scale.y;

                    NpcManager.addID(interaction.getId(), npc);
                    npc.toDeleteEntities.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>()).put("interaction", interaction.getId());
                    passengers.add(interaction);

                    npc.name.getDisplayOptions().setHeight(height);

                    SynchedEntityData interactionData = interaction.getEntityData();
                    interactionData.set(EntityDataSerializers.FLOAT.createAccessor(8), width);
                    interactionData.set(EntityDataSerializers.FLOAT.createAccessor(9), height);

                    if(Versions.isCurrentVersionSmallerThan(Versions.V1_21))
                        packets.add((Packet<? super ClientGamePacketListener>)
                                Reflections.invokeMethod(interaction, Var.obfuscated ? "dl" : "getAddEntityPacket").get());
                    else
                        packets.add(interaction.getAddEntityPacket(Var.getServerEntity(interaction, Var.getServerLevel(npc.serverPlayer))));
                    packets.add((Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(interaction.getId(), interactionData));
                }
                else
                {
                    packets.add((Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(entity.getId(), data));
                    npc.name.getDisplayOptions().setHeight(0);
                }

                if(!npc.getOption(NpcOption.HIDE_NAMETAG, player))
                {
                    if(Versions.isCurrentVersionSmallerThan(Versions.V1_21))
                        packets.add((Packet<? super ClientGamePacketListener>) Reflections.invokeMethod(
                                npc.getNameTag().getDisplay(), Var.obfuscated ? "dl" : "getAddEntityPacket").get());
                    else
                        packets.add(((Display.TextDisplay) npc.getNameTag().getDisplay()).getAddEntityPacket(
                                Var.getServerEntity((Display.TextDisplay) npc.getNameTag().getDisplay(), Var.getServerLevel(npc.serverPlayer))));

                    packets.add(
                            (Packet<? super ClientGamePacketListener>) SetEntityDataPacket.create(((Display.TextDisplay) npc.getNameTag().getDisplay()).getId(),
                                    (SynchedEntityData) npc.getNameTag().applyData(npc.isEnabled() ? npc.name.getName(player) :
                                            NpcApi.DISABLED_MESSAGE_PROVIDER.apply(player)
                                                    .appendNewline().append(npc.name.getName(player)), npc.name.getDisplayOptions())));

                    passengers.add((Display.TextDisplay) npc.getNameTag().getDisplay());
                }

                if(!passengers.isEmpty())
                {
                    entity.passengers = ImmutableList.copyOf(passengers);
                    packets.add(new ClientboundSetPassengersPacket(entity));
                }

                return new ClientboundBundlePacket(packets);
            }).loadBefore(true).type(WrappedEntitySnapshot.class);

    /**
     * NPC option to store custom tags for referencing and categorizing NPCs.
     */
    static final NpcOption<Set<String>, HashSet<String>> TAGS = new NpcOption<Set<String>, HashSet<String>>("tags", HashSet::new,
            HashSet::new, HashSet::new, HashSet::new,
            (tags, npc, player) -> null)
            .type(new TypeToken<HashSet<String>>() {}.getType());

    /**
     * NPC option to control if the NPC is enabled (visible and interactable). If false, a "DISABLED" marker may be shown. This is an internal option, typically
     * not directly set by users but controlled by {@link NPC#setEnabled(boolean)}.
     */
    static final NpcOption<Boolean, Boolean> EDITABLE = new NpcOption<>("editable", () -> false,
            aBoolean -> aBoolean, aBoolean -> aBoolean, aBoolean -> aBoolean,
            (enabled, npc, player) -> null);

    /**
     * NPC option to store the goal selector for the NPC. This allows saving and restoring the NPC's AI behavior. The serialized form stores the running state,
     * tick interval, and goal configurations. Note: Goals themselves are not fully serialized - only their class names and any serializable configuration. On
     * deserialization, goals must be re-instantiated by the plugin.
     */
    static final NpcOption<ArrayList<Goal>, ArrayList<Goal>> GOALS = new NpcOption<ArrayList<Goal>, ArrayList<Goal>>("goals", ArrayList::new,
            goals -> new ArrayList<>(goals.stream().map(Goal::copy).toList()),
            goals -> goals, goals -> goals,
            (data, npc, player) -> null)
            .type(new TypeToken<ArrayList<Goal>>(){}.getType());

    /**
     * NPC option to store custom data for the NPC. This is an internal option, typically not directly set by users but controlled by
     * {@link NPC#addCustomData(Serializable, Serializable)}.
     */
    static final NpcOption<HashMap<Serializable, Serializable>, HashMap<Serializable, Serializable>> CUSTOM_DATA =
            new NpcOption<HashMap<Serializable, Serializable>, HashMap<Serializable, Serializable>>("custom-data",
                    HashMap::new, HashMap::new,
                    aHashMap -> aHashMap, aHashMap -> aHashMap,
                    (customData, npc, player) -> null)
                    .type(new TypeToken<HashMap<Serializable, Serializable>>() {}.getType());

    /**
     * NPC option to manage visibility settings for the NPC. This controls whether the NPC should be shown to all players (including new ones) or only to
     * specific players.
     */
    static final NpcOption<NpcVisibilityManager, NpcVisibilityManager> VISIBILITY_MANAGER = new NpcOption<>("visibility-manager", NpcVisibilityManager::new,
            npcVisibilityManager ->
            {
                NpcVisibilityManager newManager = new NpcVisibilityManager();
                newManager.setShowToAllPlayers(npcVisibilityManager.shouldShowToAllPlayers());
                npcVisibilityManager.getSpecificPlayers().forEach(newManager::addSpecificPlayer);
                return newManager;
            },
            visibilityManager -> visibilityManager,
            visibilityManager ->
            {
                if(visibilityManager.getSpecificPlayers().isEmpty() && !visibilityManager.shouldShowToAllPlayers())
                    visibilityManager.setShowToAllPlayers(true);

                return visibilityManager;
            },
            (visibilityManager, npc, player) -> null).type(NpcVisibilityManager.class);

    /**
     * NPC option to store combat settings for the NPC.
     */
    static final NpcOption<NpcCombatManager, NpcCombatManager> COMBAT_MANAGER = new NpcOption<>("combat-manager", NpcCombatManager::new,
            NpcCombatManager::copy, o -> o, o -> o, (o, npc, player) -> null)
            .type(NpcCombatManager.class);

    private final String path;
    private final Supplier<T> defaultValue;
    private final Function<T, S> serializer;
    private final Function<S, T> deserializer;
    private final Function<T, T> copyFunction;
    private final TriFunction<T, NPC, Player, Object> packet;
    private Versions since = Versions.V1_20_6;
    private boolean loadBefore = false;
    private Type type;

    /**
     * Private constructor to create a new NpcOption.
     *
     * @param path         The configuration path string. Must not be null.
     * @param defaultValue The default value for the option. Can be null.
     * @param copyFunction The copy function. Must not be null.
     * @param serializer   The serialization function. Must not be null.
     * @param deserializer The deserialization function. Must not be null.
     * @param packet       The packet generation function. Must not be null.
     */
    private NpcOption(@NotNull String path, @Nullable Supplier<T> defaultValue, @NotNull Function<T, T> copyFunction, @NotNull Function<T, S> serializer, @NotNull Function<S, T> deserializer,
                      @NotNull TriFunction<T, NPC, Player, Object> packet)
    {
        this.path = path;
        this.defaultValue = defaultValue;
        this.copyFunction = copyFunction;
        this.serializer = serializer;
        this.deserializer = deserializer;
        this.packet = packet;
    }

    private static @NotNull Pair<PlayerTeam, Boolean> getTeam(@NotNull Player player, @NotNull NPC npc)
    {
        boolean isTransparent = npc.getOption(VISIBILITY, player) == NpcVisibility.TRANSPARENT;
        PlayerTeam playerTeam = ((CraftScoreboard) player.getScoreboard()).getHandle().getPlayersTeam(player.getScoreboardEntryName());
        String teamName = isTransparent ? "trans-" + player.getEntityId() : npc.getGameProfileName();
        boolean modified = TeamManager.exists(player, teamName) || (playerTeam != null && isTransparent);
        PlayerTeam wrappedPlayerTeam = playerTeam != null && isTransparent ? playerTeam : (PlayerTeam) TeamManager.create(player, teamName);
        return new ImmutablePair<>(wrappedPlayerTeam, modified);
    }

    /**
     * Retrieves all declared {@link NpcOption} constants within this class using reflection.
     *
     * @return An array of {@link NpcOption} instances. Will not be null.
     */
    public static @NotNull NpcOption<?, ?>[] values()
    {
        List<Field> fields = Arrays.stream(NpcOption.class.getDeclaredFields()).filter(field -> field.getType().equals(NpcOption.class)).toList();

        NpcOption<?, ?>[] values = new NpcOption[fields.size()];

        for(int i = 0; i < fields.size(); i++)
        {
            try
            {
                values[i] = (NpcOption<?, ?>) fields.get(i).get(null);
            }
            catch(IllegalAccessException e)
            {
            }
        }

        return values;
    }

    /**
     * Retrieves an {@link NpcOption} instance by its configuration path.
     *
     * @param path The configuration path string to search for. Must not be null.
     * @return An {@link Optional} containing the found {@link NpcOption}, or an empty Optional if no option matches the path.
     */
    public static @NotNull Optional<NpcOption<?, ?>> getOption(@NotNull String path)
    {
        return Arrays.stream(values()).filter(npcOption -> npcOption.getPath().equals(path)).findFirst();
    }

    /**
     * Sets the minimum Minecraft version required for this option. Used for options that are only available in newer versions of the game.
     *
     * @param since The minimum {@link Versions} required. Must not be null.
     * @return This {@link NpcOption} instance for method chaining.
     */
    public @NotNull NpcOption<T, S> since(@NotNull Versions since)
    {
        this.since = since;
        return this;
    }

    private NpcOption<T, S> type(Type type)
    {
        this.type = type;
        return this;
    }

    /**
     * Sets whether this option should be loaded before other options.
     *
     * @param loadBefore Whether this option should be loaded before other options.
     * @return This {@link NpcOption} instance for method chaining.
     */
    public @NotNull NpcOption<T, S> loadBefore(boolean loadBefore)
    {
        this.loadBefore = loadBefore;
        return this;
    }

    /**
     * Returns whether this option should be loaded before other options.
     *
     * @return {@code true} if this option should be loaded before other options, {@code false} otherwise.
     */
    public boolean loadBefore()
    {
        return loadBefore;
    }

    /**
     * Checks if this NPC option is compatible with the current server version. An option is compatible if the current server version is greater than or equal
     * to the version specified by {@link #since()}.
     *
     * @return {@code true} if the option is compatible, {@code false} otherwise.
     */
    public boolean isCompatible()
    {
        return !Versions.isCurrentVersionSmallerThan(since);
    }

    /**
     * Gets the minimum Minecraft version required for this option.
     *
     * @return The {@link Versions} instance.
     */
    public Versions since()
    {
        return since;
    }

    /**
     * Gets the default value for this option.
     *
     * @return The default value, which can be null if defined as such.
     */
    public @Nullable T getDefaultValue()
    {
        return defaultValue.get();
    }

    /**
     * Creates a copy of the current value
     *
     * @param value The current value which should be copied
     * @return A copy of the current value
     */
    public @NotNull T copy(@NotNull T value)
    {
        return copyFunction.apply(value);
    }

    /**
     * Gets the configuration path string for this option.
     *
     * @return The path string. Will not be null.
     */
    public @NotNull String getPath()
    {
        return path;
    }

    /**
     * Serializes the given value (of type T) into its serializable form (type S).
     *
     * @param var1 The value to serialize. Can be null.
     * @return The serialized value. Can be null if the input or serializer result is null.
     * @throws RuntimeException if a {@link ClassCastException} occurs during serialization, indicating an incorrect type was passed.
     */
    @SuppressWarnings("unchecked")
    public @Nullable S serialize(@Nullable Object var1)
    {
        try
        {
            return serializer.apply((T) var1);
        }
        catch(ClassCastException e)
        {
            throw new RuntimeException(path + " -> " + var1);
        }
    }

    /**
     * Deserializes the given value (of type S) back into its usable form (type T).
     *
     * @param var1 The serialized value to deserialize. Can be null.
     * @return The deserialized value. Can be null if the input or deserializer result is null.
     */
    public @Nullable T deserialize(@Nullable S var1)
    {
        try
        {
            return deserializer.apply(var1);
        }
        catch(ClassCastException e)
        {
            return null;
        }
    }

    @ApiStatus.Internal
    public @Nullable Type getType()
    {
        return type;
    }

    /**
     * Generates the network packet(s) needed to apply this option's value to an NPC for a specific player. The method checks for version compatibility before
     * generating the packet.
     *
     * @param npc    The {@link NPC} to apply the option to. Must not be null.
     * @param player The {@link Player} who will receive the update. Must not be null.
     * @return An {@link Optional} containing the {@link Packet} if one is generated and the option is compatible, otherwise an empty Optional.
     */
    public @NotNull Optional<Object> getPacket(@NotNull NPC npc, Player player)
    {
        return getPacket(npc, player, npc.getOption(this, player));
    }

    /**
     * Generates the network packet(s) needed to apply this option's value to an NPC for a specific player. The method checks for version compatibility before
     * generating the packet.
     *
     * @param npc    The {@link NPC} to apply the option to. Must not be null.
     * @param player The {@link Player} who will receive the update. Must not be null.
     * @param value  The value to apply to the option.
     * @return An {@link Optional} containing the {@link Packet} if one is generated and the option is compatible, otherwise an empty Optional.
     */
    public @NotNull Optional<Object> getPacket(@NotNull NPC npc, Player player, T value)
    {
        if(packet == null || !isCompatible())
            return Optional.empty();

        return Optional.ofNullable(packet.apply(value, npc, player));
    }

    @Override
    public boolean equals(Object obj)
    {
        if(!(obj instanceof NpcOption<?, ?> npcOption))
            return false;

        return npcOption.getPath().equals(getPath());
    }

    @Override
    public int hashCode()
    {
        return getPath().hashCode();
    }
}