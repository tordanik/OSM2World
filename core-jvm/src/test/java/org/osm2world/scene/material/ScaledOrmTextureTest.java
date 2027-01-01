package org.osm2world.scene.material;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.osm2world.scene.material.TextureTestUtil.drawSingleColorTexture;

import org.junit.Test;
import org.osm2world.scene.color.Color;
import org.osm2world.test.JvmOnly;
import org.osm2world.util.platform.image.ImageImplementationJvm;

@JvmOnly("uses AWT and ImageImplementationJvm")
public class ScaledOrmTextureTest {

	static {
		ImageImplementationJvm.register();
	}

	@Test
	public void testFactorsOne() {
		TextureData texture = drawSingleColorTexture(new Color(255, 200, 100));
		assertSame(texture, ScaledOrmTexture.of(texture, 1, 1));
	}

	@Test
	public void testFactors() {

		TextureData texture = drawSingleColorTexture(new Color(250, 200, 255));
		TextureData result = ScaledOrmTexture.of(texture, 0.5, 0.0);

		int rgb = result.getBufferedImage().getRGB(3, 7);
		assertEquals(250, (rgb >> 16) & 0xFF); // occlusion is unchanged
		assertEquals(100, (rgb >> 8) & 0xFF);
		assertEquals(0, rgb & 0xFF);
		assertEquals(0xFF, (rgb >>> 24));

	}

}
