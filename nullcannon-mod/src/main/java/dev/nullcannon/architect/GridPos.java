package dev.nullcannon.architect;

/** Local manifest coordinates, independent of Minecraft world classes. */
public record GridPos(int x, int y, int z) implements Comparable<GridPos> {
	@Override
	public int compareTo(GridPos other) {
		int c = Integer.compare(y, other.y);
		if (c == 0) c = Integer.compare(z, other.z);
		if (c == 0) c = Integer.compare(x, other.x);
		return c;
	}
}
