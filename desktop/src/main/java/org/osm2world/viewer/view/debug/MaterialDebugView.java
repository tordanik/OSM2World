package org.osm2world.viewer.view.debug;

import org.osm2world.scene.mesh.MeshWithMetadata;

public class MaterialDebugView extends MeshMetadataDebugView {

	public MaterialDebugView() {
		super("Materials");
	}

	@Override
	protected String metadataValueFor(MeshWithMetadata m) {
		return Integer.toString(m.mesh().material.hashCode());
	}

}