package vn.shinnono;

import java.lang.invoke.MethodHandles;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vn.shinnono.modules.EasyPlaceModule;
import vn.shinnono.modules.SchematicAuraModule;
import vn.shinnono.modules.SchematicBuilderModule;

public class Shinnono extends MeteorAddon {
    public static final Logger LOG = LoggerFactory.getLogger("Shinnono");
    public static final Category CATEGORY = new Category("Shinnono");

    @Override
    public void onInitialize() {
        // Lets Orbit invoke @EventHandler methods declared in this package.
        MeteorClient.EVENT_BUS.registerLambdaFactory(getPackage(),
            (lookupInMethod, klass) -> (MethodHandles.Lookup) lookupInMethod.invoke(null, klass, MethodHandles.lookup()));

        Modules.get().add(new EasyPlaceModule());
        Modules.get().add(new SchematicBuilderModule());
        Modules.get().add(new SchematicBuilderModule("schematic-easy-place",
            "Easy Place by blueprint: look at a spot the cyan ghost marks and the right block is placed with the right orientation.", true));
        Modules.get().add(new SchematicAuraModule());
        LOG.info("Shinnono initialized");
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
    }

    @Override
    public String getPackage() {
        return "vn.shinnono";
    }
}
