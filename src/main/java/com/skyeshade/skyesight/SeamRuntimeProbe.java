package com.skyeshade.skyesight;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.portal.*;
import com.skyeshade.skyesight.server.portal.*;
import com.skyeshade.skyesight.network.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import net.minecraft.core.*;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import org.joml.Quaternionf;
public final class SeamRuntimeProbe {
 public static volatile String result="unset";
 public static void setup(ServerPlayer p) {
  var r=new Quaternionf().rotateX((float)Math.PI/2);
  var d=new PortalRegionDefinition(net.minecraft.resources.ResourceLocation.parse("skyesight:seam_probe"),
   new PortalRegionFrame(Level.OVERWORLD,new Vec3(8,100,8),r),new PortalRegionFrame(Level.NETHER,new Vec3(10008,100,10008),new Quaternionf(r).rotateY((float)Math.PI)),
   PortalRegionShape.rectangle(-10000,-24,10000,24),PortalSidedness.BOTH,true,64,8,4).withBehavior(PortalBehavior.TRAVERSABLE);
  PortalRegionManager.put(p.server,d);
  p.teleportTo(p.server.overworld(),8.5,102,8.5,java.util.Set.of(),0,90);
  p.gameMode.changeGameModeForPlayer(GameType.CREATIVE);p.getAbilities().flying=true;p.onUpdateAbilities();
  com.skyeshade.skyesight.server.SkyesightServerChunkLoader.updateLoadedView(p,net.minecraft.resources.ResourceLocation.parse("skyesight:probe_warm"),p.server.getLevel(Level.NETHER),625,625,2);
  result="setup";
 }
 public static void test(ServerPlayer p) {
  var level=p.server.getLevel(Level.NETHER);var pos=new BlockPos(10008,99,10008);
  if(level.getChunkSource().getChunkNow(625,625)==null){result="not ready";return;}
  var report=new StringBuilder();
  for(int x=7;x<=10;x++)for(int z=7;z<=10;z++)for(int y=97;y<=105;y++) {
   p.server.overworld().setBlock(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState(),3);
   level.setBlock(new BlockPos(x+10000,y,z+10000),Blocks.AIR.defaultBlockState(),3);
  }
  var link=TraversalPortalManager.links(Level.OVERWORLD).stream().filter(l->l.aperture() instanceof PortalRegionAperture).findFirst().orElseThrow();
  for(var state:java.util.List.of(Blocks.STONE.defaultBlockState(),Blocks.STONE_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE,net.minecraft.world.level.block.state.properties.SlabType.TOP),Blocks.STONE_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF,net.minecraft.world.level.block.state.properties.Half.TOP))) {
   level.setBlock(pos,state,3);p.setPos(8.5,100.25,8.5);p.setDeltaMovement(Vec3.ZERO);p.noPhysics=false;
   var box=p.getBoundingBox().expandTowards(0,-1,0);
   var shapes=PortalCollisions.collect(p.level(),p,box,p.level().getCollisions(p,box));
   double dy=-1;for(var s:shapes)dy=s.collide(Direction.Axis.Y,p.getBoundingBox(),dy);
   p.move(MoverType.SELF,new Vec3(0,-1,0));
   report.append(state.getBlock()).append(" dy=").append(dy).append(" feet=").append(p.getY()).append(" eye=").append(p.getEyeY()).append(";");
  }
  level.setBlock(pos,Blocks.STONE.defaultBlockState(),3);p.setPos(8.5,100.25,8.5);p.setXRot(90);p.setYRot(0);
  var ray=SkyesightPortalRaycast.trace(new SkyesightServerPortalRays(p.server,p,TraversalPortalManager::links,e->false),Level.OVERWORLD,p.getEyePosition(),p.getLookAngle(),5,1);
  report.append("ray=").append(ray.end()).append("/").append(ray.dimension().location()).append("/").append(ray.hit());
  PortalInteractions.handle(p,new SkyesightPortalInteractionPayload(link.id(),link.revision(),1000,SkyesightPortalInteractionPayload.Action.START,pos));
  report.append(" broken=").append(level.getBlockState(pos).isAir());
  level.setBlock(pos,Blocks.STONE.defaultBlockState(),3);
  p.setPos(9.5,101,8.5);p.setYRot(90);p.setXRot(69.1f);
  p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STONE));
  try(var scope=PortalInteractionContext.open(p,level,link)) {
   var hit=new BlockHitResult(new Vec3(10008.5,100,10008.5),Direction.UP,pos,false);
   report.append(" place=").append(p.gameMode.useItemOn(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND,hit));
  }
  report.append(" source=").append(p.server.overworld().getBlockState(new BlockPos(8,100,8))).append(" dest=").append(level.getBlockState(new BlockPos(10008,100,10008)));
  result=report.toString();
 }
}
