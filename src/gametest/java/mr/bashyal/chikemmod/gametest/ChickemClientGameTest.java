package mr.bashyal.chikemmod.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import mr.bashyal.chikemmod.entity.MountableChickenEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Rides each special chickem in a real client, with the integrated and a dedicated server. Run: ./gradlew runClientGameTest */
public class ChickemClientGameTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("chickem-gametest");

    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            testAll(context, world.getServer(), world.getConnection(), "singleplayer");
        }
        try (var server = context.worldBuilder().createServer(); var connection = server.connect()) {
            testAll(context, server, connection, "dedicated");
        }
    }

    private static void testAll(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String where) {
        connection.waitForChunksRender();
        server.runCommand("gamemode survival @a");
        server.runCommand("difficulty peaceful");
        dash(context, server, where);
        dashSlowdown(context, server, where);
        slowFall(context, server, where);
        luck(context, server, where);
    }

    private static void dash(ClientGameTestContext context, TestServerContext server, String where) {
        mount(context, server, "DASH", 0);
        double[] first = pressDash(context, server, where + " first dash");
        double[] early = pressDash(context, server, where + " dash during cooldown");
        context.waitTicks(100);
        double[] second = pressDash(context, server, where + " dash after cooldown");

        check(first[0] > 3 && first[1] > 3, where + ": dash did not move the chickem forward");
        check(Math.abs(early[0]) < 0.5 && Math.abs(early[1]) < 0.5, where + ": dash ignored its cooldown");
        check(second[0] > 3 && second[1] > 3, where + ": dash did not recharge");
    }

    /** Checks the brief slowdown after a dash: applied on the server, synced to the rider, and then over. */
    private static void dashSlowdown(ClientGameTestContext context, TestServerContext server, String where) {
        mount(context, server, "DASH", 0);
        context.getInput().pressKey(InputConstants.KEY_J);
        context.waitTicks(2);

        boolean slowingServer = server.computeOnServer(s -> chickem(player(s)).isDashSlowingDown());
        boolean slowingClient = context.computeOnClient(client ->
                ((MountableChickenEntity) client.player.getVehicle()).isDashSlowingDown());
        float slowedSpeed = context.computeOnClient(client ->
                ((MountableChickenEntity) client.player.getVehicle()).getRiddenSpeed());

        context.waitTicks(MountableChickenEntity.DASH_SLOWDOWN_TICKS + 5);

        boolean stillSlowingServer = server.computeOnServer(s -> chickem(player(s)).isDashSlowingDown());
        float normalSpeed = context.computeOnClient(client ->
                ((MountableChickenEntity) client.player.getVehicle()).getRiddenSpeed());
        LOGGER.info("{} post-dash slowdown: server {}, client {}, ridden speed {} -> {}, still slowing after {} ticks: server {}",
                where, slowingServer, slowingClient, slowedSpeed, normalSpeed,
                MountableChickenEntity.DASH_SLOWDOWN_TICKS + 5, stillSlowingServer);

        check(slowingServer, where + ": server did not apply the post-dash slowdown");
        check(slowingClient, where + ": rider client did not receive the post-dash slowdown");
        check(slowedSpeed < normalSpeed * 0.75F, where + ": post-dash slowdown did not reduce the ridden speed");
        check(!stillSlowingServer, where + ": post-dash slowdown outlasted its duration");
    }

    /** Presses the default dash key; returns the distance moved towards where the rider looks (west) on {client, server}. */
    private static double[] pressDash(ClientGameTestContext context, TestServerContext server, String label) {
        Vec3 clientBefore = clientPos(context);
        Vec3 serverBefore = serverPos(server);
        context.getInput().pressKey(InputConstants.KEY_J);
        for (int tick = 1; tick <= 4; tick++) {
            context.waitTick();
            LOGGER.info("{} tick {}: client pos {} velocity {}", label, tick, clientPos(context),
                    context.computeOnClient(client -> client.player.getVehicle().getDeltaMovement()));
        }
        context.waitTicks(26);
        Vec3 clientAfter = clientPos(context);
        Vec3 serverAfter = serverPos(server);
        double[] moved = {clientBefore.x - clientAfter.x, serverBefore.x - serverAfter.x};
        LOGGER.info("{}: client {} -> {} ({} blocks), server {} -> {} ({} blocks)", label,
                clientBefore, clientAfter, moved[0], serverBefore, serverAfter, moved[1]);
        return moved;
    }

    private static void slowFall(ClientGameTestContext context, TestServerContext server, String where) {
        int normalTicks = fallTicks(context, server, "NORMAL");
        int slowTicks = fallTicks(context, server, "SLOW_FALL");
        float health = server.computeOnServer(s -> chickem(player(s)).getHealth());
        LOGGER.info("{} 20 block ridden fall: NORMAL {} ticks, SLOW_FALL {} ticks, SLOW_FALL health after {}", where, normalTicks, slowTicks, health);
        check(slowTicks > normalTicks, where + ": Featherfall does not fall slower");
        check(health == 4.0F, where + ": Featherfall took fall damage");
    }

    private static int fallTicks(ClientGameTestContext context, TestServerContext server, String type) {
        mount(context, server, type, 20);
        return context.waitFor(client -> client.player.getVehicle().onGround(), 600);
    }

    private static void luck(ClientGameTestContext context, TestServerContext server, String where) {
        server.runCommand("effect clear @a");
        mount(context, server, "LUCK", 0);
        context.waitTicks(110);
        boolean onServer = server.computeOnServer(s -> player(s).hasEffect(MobEffects.LUCK));
        boolean onClient = context.computeOnClient(client -> client.player.hasEffect(MobEffects.LUCK));
        LOGGER.info("{} Lucky Beak gave Luck: server {}, client {}", where, onServer, onClient);
        check(onServer && onClient, where + ": Lucky Beak gave no Luck");
    }

    /** Replaces the player's mount with a new chickem of the given type, at the given height above the ground. */
    private static void mount(ClientGameTestContext context, TestServerContext server, String type, int height) {
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            if (player.getVehicle() != null) {
                player.getVehicle().discard();
            }
        });
        context.waitFor(client -> client.player.getVehicle() == null && client.player.onGround());
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            MountableChickenEntity chickem = new MountableChickenEntity(player.level());
            chickem.setChickenType(type);
            chickem.snapTo(player.getX(), player.getY() + height, player.getZ(), 0, 0);
            player.level().addFreshEntity(chickem);
            check(player.startRiding(chickem), "could not ride " + type);
        });
        context.waitFor(client -> client.player.getVehicle() instanceof MountableChickenEntity);
        context.getInput().lookAt(90, 0);
        if (height == 0) {
            context.waitTicks(20);
        }
    }

    private static Vec3 clientPos(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getVehicle().position());
    }

    private static Vec3 serverPos(TestServerContext server) {
        return server.computeOnServer(s -> chickem(player(s)).position());
    }

    private static MountableChickenEntity chickem(ServerPlayer player) {
        return (MountableChickenEntity) player.getVehicle();
    }

    private static ServerPlayer player(net.minecraft.server.MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
