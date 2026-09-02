package com.cuzz.rookiearcheology;

import com.cuzz.rookiearcheology.model.ContentDefinitions.*;
import com.cuzz.rookiearcheology.model.ContentDefinitions;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

final class ContentDefinitionsTest {
    @Test void weightedPoolsOnlyProduceConfiguredItems() {
        LootPool pool = new LootPool("fish", List.of(new WeightedItem("a",1), new WeightedItem("b",1)));
        Random random = new Random(42);
        int count = 0;
        for(int i=0;i<5000;i++) {
            String result = pool.choose(random);
            assertTrue(result.equals("a") || result.equals("b"));
            if(result.equals("a")) count++;
        }
        assertTrue(count > 2000 && count < 3000);
    }
    @Test void invalidWeightsAndEmptyPoolsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new WeightedItem("a", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new WeightedItem("a", 0));
        assertThrows(IllegalArgumentException.class, () -> new LootPool("empty",List.of()));
        assertThrows(IllegalArgumentException.class, () -> new LootPool("overflow",List.of(new WeightedItem("a",Double.MAX_VALUE),new WeightedItem("b",Double.MAX_VALUE))));
    }
    @Test void rewardRequirementsAndRecipeCollectionsAreImmutable() {
        Set<String> requirements = new HashSet<>(Set.of("fish"));
        Reward reward = new Reward("first_fish","fish",requirements,List.of(new Ingredient("minecraft:emerald",4)));
        requirements.clear();
        assertEquals(Set.of("fish"), reward.requires());
        assertThrows(UnsupportedOperationException.class, () -> reward.requires().clear());
        assertThrows(IllegalArgumentException.class, () -> new Ingredient("a", 0));
        assertThrows(IllegalArgumentException.class, () -> new RestorationRecipe("bad","bad","clean",List.of(new Ingredient("a",1)),Set.of(),1,new Ingredient("b",1)));
    }
    @Test void overlappingAmountsAndToolSetsCannotCreateAmbiguousRecipes() {
        var first = new RestorationRecipe("a","a","clean", List.of(new Ingredient("part",1)), Set.of("brush"),1,new Ingredient("out",1));
        var larger = new RestorationRecipe("b","b","clean", List.of(new Ingredient("part",2)), Set.of("brush", "brush2"),1,new Ingredient("out2",1));
        var otherTool = new RestorationRecipe("c","c","clean", List.of(new Ingredient("part",1)), Set.of("chisel"),1,new Ingredient("out3",1));
        var freeTool = new RestorationRecipe("d","d","assemble", List.of(new Ingredient("part",1)), Set.of(),0,new Ingredient("out4",1));
        assertTrue(ContentDefinitions.ambiguous(first, larger));
        assertFalse(ContentDefinitions.ambiguous(first, otherTool));
        assertTrue(ContentDefinitions.ambiguous(first, freeTool));
    }
}
