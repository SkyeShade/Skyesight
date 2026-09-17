package com.skyeshade.skyesight.api;

import java.util.List;

/** Union of integer-aligned rectangles in surface U/V coordinates, including disconnected strips/holes. */
public final class PortalRegionShape {
    private final List<Strip> strips;
    private final Node index;
    /** Bounds definition packets and per-window intersection work. */
    public static final int MAX_STRIPS = 4096;
    public PortalRegionShape(List<Strip> strips) {
        this.strips = List.copyOf(strips);
        if (strips.isEmpty() || strips.size() > MAX_STRIPS) throw new IllegalArgumentException("1..4096 strips required");
        index = new Node(new java.util.ArrayList<>(strips), 0);
    }
    public List<Strip> strips() { return strips; }
    @Override public boolean equals(Object o) { return o instanceof PortalRegionShape s && strips.equals(s.strips); }
    @Override public int hashCode() { return strips.hashCode(); }
    @Override public String toString() { return "PortalRegionShape[strips="+strips+"]"; }
    public record Strip(int minU, int minV, int maxU, int maxV) {
        public Strip {
            if (minU >= maxU || minV >= maxV || Math.abs((long)minU) > 30_000_000
                    || Math.abs((long)maxU) > 30_000_000 || Math.abs((long)minV) > 30_000_000
                    || Math.abs((long)maxV) > 30_000_000) throw new IllegalArgumentException("Invalid region strip");
        }
        public boolean contains(double u, double v) { return u >= minU && u < maxU && v >= minV && v < maxV; }
    }
    public boolean contains(double u, double v) {
        return index.contains(u,v);
    }
    /** Immutable bounding-volume tree: storage scales with strips, never total region length. */
    public List<Strip> intersecting(double minU,double minV,double maxU,double maxV) {
        var result=new java.util.ArrayList<Strip>();
        index.query(minU,minV,maxU,maxV,result); return result;
    }
    private static final class Node {
        final int minU,minV,maxU,maxV;
        final Node left,right;
        final List<Strip> leaves;
        Node(java.util.ArrayList<Strip> strips,int depth) {
            minU=strips.stream().mapToInt(Strip::minU).min().orElseThrow();
            minV=strips.stream().mapToInt(Strip::minV).min().orElseThrow();
            maxU=strips.stream().mapToInt(Strip::maxU).max().orElseThrow();
            maxV=strips.stream().mapToInt(Strip::maxV).max().orElseThrow();
            if(strips.size()<=8) { leaves=List.copyOf(strips);left=right=null; }
            else {
                boolean u=maxU-minU>=maxV-minV;
                strips.sort(java.util.Comparator.comparingLong(s->u?(long)s.minU+s.maxU:(long)s.minV+s.maxV));
                int mid=strips.size()/2; leaves=null;
                left=new Node(new java.util.ArrayList<>(strips.subList(0,mid)),depth+1);
                right=new Node(new java.util.ArrayList<>(strips.subList(mid,strips.size())),depth+1);
            }
        }
        boolean contains(double u,double v) {
            if(u<minU || u>=maxU || v<minV || v>=maxV)return false;
            if(leaves==null)return left.contains(u,v)||right.contains(u,v);
            for(var s:leaves)if(s.contains(u,v))return true;
            return false;
        }
        void query(double a,double b,double c,double d,List<Strip> out) {
            if(c<=minU || a>=maxU || d<=minV || b>=maxV)return;
            if(leaves==null){left.query(a,b,c,d,out);right.query(a,b,c,d,out);}
            else for(var s:leaves)if(c>s.minU && a<s.maxU && d>s.minV && b<s.maxV)out.add(s);
        }
    }
    public static PortalRegionShape rectangle(int minU, int minV, int maxU, int maxV) {
        return new PortalRegionShape(List.of(new Strip(minU,minV,maxU,maxV)));
    }
}
