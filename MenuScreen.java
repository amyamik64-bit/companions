package comp.client;

import comp.Payloads;
import comp.Task;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public class MenuScreen extends Screen {
    private final int entityId;

    public MenuScreen(int entityId) {
        super(Text.literal(entityId < 0 ? "Сколько компаньонов позвать?" : "Задание для компаньона"));
        this.entityId = entityId;
    }

    @Override
    protected void init() {
        int x = width / 2 - 75;
        int y = height / 2 - 90;
        if (entityId < 0) {
            for (int i = 1; i <= 4; i++) {
                int n = i;
                button(String.valueOf(i), x, y + i * 24, () -> ClientPlayNetworking.send(new Payloads.Spawn(n)));
            }
            button("Оставить как есть", x, y + 5 * 24, () -> { });
        } else {
            int row = 0;
            for (Task t : Task.values())
                button(t.title, x, y + row++ * 22,
                        () -> ClientPlayNetworking.send(new Payloads.Order(entityId, t.ordinal())));
            button("Отдай вещи", x, y + row * 22,
                    () -> ClientPlayNetworking.send(new Payloads.Order(entityId, -1)));
        }
    }

    private void button(String label, int x, int y, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
            action.run();
            close();
        }).dimensions(x, y, 150, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, height / 2 - 105, 0xFFFFFF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
