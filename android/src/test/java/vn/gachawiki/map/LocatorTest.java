package vn.gachawiki.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;

/** Real minimaps cut from the game's App Store screenshots, on the real map. Needs the offline pack (tools/build_offline.py). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LocatorTest {
    Locator loc;
    int size;

    static int[] pixels(Bitmap b) {
        int[] p = new int[b.getWidth() * b.getHeight()];
        b.getPixels(p, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return p;
    }

    @Before public void map() throws Exception {
        File info = new File("offline-assets/" + Net.assetKey(MapData.API + "info?map_id=2&app_sn=ys_obc&lang=vi-vn"));
        Assume.assumeTrue(info.exists());
        MapData d = MapData.load(2, url -> new java.io.FileInputStream("offline-assets/" + Net.assetKey(url)));
        loc = new Locator((z, x, y) -> {
            try {
                Bitmap b = BitmapFactory.decodeFile("offline-assets/" + Net.assetKey(d.tileUrl(z, x, y)));
                return b == null ? null : pixels(b);
            } catch (Exception e) {
                return null;
            }
        }, d.width, d.height);
    }

    int[] mini(String name) {
        Bitmap b = BitmapFactory.decodeFile("src/test/resources/minimaps/" + name + ".png");
        size = b.getWidth();
        return pixels(b);
    }

    @Test public void findsThePlayerAnywhereInTheOpenWorld() {
        Object[][] shots = {{"nodkrai", 13048, 17076}, {"inazuma", 27824, 21212}, {"liyue", 23548, 18016}, {"sumeru", 20136, 20412}, {"mondstadt", 22500, 18564}};
        for (Object[] s : shots) {
            int[] m = mini((String) s[0]);
            long t = System.nanoTime();
            Locator.Fix f = loc.find(m, size);
            System.out.println(s[0] + " " + (f == null ? null : f.x + "," + f.y + " " + f.score) + " " + (System.nanoTime() - t) / 1000000 + " ms");
            assertNotNull((String) s[0], f);
            assertEquals((Integer) s[1], f.x, 16);
            assertEquals((Integer) s[2], f.y, 16);
        }
    }

    @Test public void findsTownsNearAHintAndKeepsFollowing() {
        int[] m = mini("natlan");
        Locator.Fix f = loc.hint(m, size, 15880 - 230, 20064 + 190);
        assertNotNull(f);
        assertEquals(15880, f.x, 16);
        assertEquals(20064, f.y, 16);
        assertEquals(Locator.TOWN, f.radius, 0);
        long t = System.nanoTime();
        Locator.Fix g = loc.around(m, size, f.x + 60, f.y - 50, 100);
        System.out.println("follow " + (System.nanoTime() - t) / 1000000 + " ms " + g.score);
        assertEquals(f.x, g.x, 1);
    }

    @Test public void saysNothingWhenThePlaceIsNotOnTheMap() {
        for (String s : new String[]{"palace", "underwater"}) {
            assertNull(s, loc.find(mini(s), size));
            assertNull(s, loc.around(mini(s), size, 23548, 18016, 100)); // and does not cling to the last place either
        }
        for (String s : new String[]{"sumeru", "inazuma", "mondstadt", "natlan"}) assertNull(s, loc.around(mini(s), size, 23548, 18016, 100));
    }
}
