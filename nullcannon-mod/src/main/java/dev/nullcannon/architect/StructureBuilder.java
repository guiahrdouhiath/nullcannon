package dev.nullcannon.architect;

import java.util.LinkedHashMap;
import java.util.Map;

/** Package-private bounded mutable buffer; never escapes the pure generation pipeline. */
final class StructureBuilder {
	private final int width;
	private final int height;
	private final int depth;
	private final int blockLimit;
	private final Map<GridPos, String> blocks = new LinkedHashMap<>();

	StructureBuilder(int width, int height, int depth, int blockLimit) {
		this.width = width;
		this.height = height;
		this.depth = depth;
		this.blockLimit = blockLimit;
	}

	void put(int x, int y, int z, String state) {
		if (x < 0 || y < 0 || z < 0 || x >= width || y >= height || z >= depth) {
			throw new IllegalArgumentException("generated block exceeds declared bounds: " + x + "," + y + "," + z);
		}
		if (state == null || state.isBlank()) throw new IllegalArgumentException("empty block state");
		GridPos pos = new GridPos(x, y, z);
		if (!blocks.containsKey(pos) && blocks.size() >= blockLimit) throw new IllegalStateException("architect block limit exceeded: " + blockLimit);
		blocks.put(pos, state);
	}

	void remove(int x, int y, int z) {
		blocks.remove(new GridPos(x, y, z));
	}

	String get(int x, int y, int z) {
		return blocks.get(new GridPos(x, y, z));
	}

	Map<GridPos, String> snapshot() {
		return Map.copyOf(blocks);
	}
}
