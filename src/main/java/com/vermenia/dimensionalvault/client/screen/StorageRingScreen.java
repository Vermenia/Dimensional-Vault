package com.vermenia.dimensionalvault.client.screen;

import com.vermenia.dimensionalvault.client.search.ClientTooltipSearch;
import com.vermenia.dimensionalvault.menu.StorageRingMenu;
import com.vermenia.dimensionalvault.network.SearchQueryPayload;
import com.vermenia.dimensionalvault.storage.StorageSearch;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.neoforged.neoforge.network.PacketDistributor;
import com.vermenia.dimensionalvault.storage.VaultAccess;

public final class StorageRingScreen extends AbstractContainerScreen<StorageRingMenu> {
    private static final int PANEL_COLOR = 0xFF171B26;
    private static final int BORDER_COLOR = 0xFF59647A;
    private static final int SLOT_COLOR = 0xFF252C3C;
    private static final String[] COUNT_SUFFIXES = {"", "K", "M", "B", "T", "Q", "Qi"};
    private EditBox searchBox;
    private String pendingQuery = "";
    private int searchDelay;
    private Button previousButton;
    private Button nextButton;
    private Button accessButton;
    private Button sortButton;

    public StorageRingScreen(StorageRingMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 194;
        imageHeight = 238;
        inventoryLabelY = 121;
    }

    @Override
    protected void init() {
        super.init();
        searchBox = new EditBox(font, leftPos + 82, topPos + 4, 104, 14, Component.translatable("container.dimensionalvault.search"));
        searchBox.setMaxLength(StorageSearch.MAX_QUERY_LENGTH);
        searchBox.setHint(Component.translatable("container.dimensionalvault.search"));
        searchBox.setResponder(query -> {
            pendingQuery = query;
            searchDelay = 4;
        });
        addRenderableWidget(searchBox);
        previousButton = addRenderableWidget(Button.builder(Component.literal("‹"), button -> changePage(StorageRingMenu.BUTTON_PREVIOUS))
                .bounds(leftPos + 16, topPos + 109, 22, 16)
                .build());
        sortButton = addRenderableWidget(Button.builder(Component.literal("A-Z"), button -> changePage(StorageRingMenu.BUTTON_SORT))
                .bounds(leftPos + 41, topPos + 109, 31, 16)
                .build());
        accessButton = addRenderableWidget(Button.builder(Component.empty(), button -> changePage(StorageRingMenu.BUTTON_ACCESS))
                .bounds(leftPos + 75, topPos + 109, 74, 16)
                .build());
        nextButton = addRenderableWidget(Button.builder(Component.literal("›"), button -> changePage(StorageRingMenu.BUTTON_NEXT))
                .bounds(leftPos + imageWidth - 38, topPos + 109, 22, 16)
                .build());
        addRenderableWidget(Button.builder(
                        Component.translatable("container.dimensionalvault.deposit_all"),
                        button -> changePage(StorageRingMenu.BUTTON_DEPOSIT_ALL))
                .bounds(leftPos + 16, topPos + 212, imageWidth - 32, 16)
                .build());
    }

    @Override
    protected void containerTick() {
        ClientTooltipSearch.tickIndex();
        if (searchDelay > 0 && --searchDelay == 0) {
            if (StorageSearch.normalize(pendingQuery).isEmpty() || ClientTooltipSearch.isIndexReady()) {
                PacketDistributor.sendToServer(new SearchQueryPayload(
                        menu.containerId,
                        pendingQuery,
                        ClientTooltipSearch.findMatchingItemIds(pendingQuery)
                ));
            } else {
                searchDelay = 1;
            }
        }
        previousButton.active = menu.page() > 0;
        nextButton.active = menu.page() + 1 < menu.pageCount();
        accessButton.active = menu.canManage();
        String accessKey = menu.accessMode() == VaultAccess.AccessMode.PUBLIC
                ? "container.dimensionalvault.access.public"
                : "container.dimensionalvault.access.private";
        accessButton.setMessage(Component.translatable(
                "container.dimensionalvault.access_status",
                Component.translatable(accessKey),
                menu.page() + 1,
                menu.pageCount()
        ));
        if (menu.sortsByName()) {
            sortButton.setMessage(Component.literal("A-Z"));
            sortButton.setTooltip(Tooltip.create(Component.translatable("container.dimensionalvault.sort.current.name")));
        } else if (menu.sortsByCreativeTab()) {
            sortButton.setMessage(Component.literal("TAB"));
            sortButton.setTooltip(Tooltip.create(Component.translatable("container.dimensionalvault.sort.current.tab")));
        } else {
            sortButton.setMessage(Component.literal("≡"));
            sortButton.setTooltip(Tooltip.create(Component.translatable("container.dimensionalvault.sort.current.insertion")));
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderStoredAmounts(graphics);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, PANEL_COLOR);
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + 1, BORDER_COLOR);
        graphics.fill(leftPos, topPos + imageHeight - 1, leftPos + imageWidth, topPos + imageHeight, BORDER_COLOR);
        graphics.fill(leftPos, topPos, leftPos + 1, topPos + imageHeight, BORDER_COLOR);
        graphics.fill(leftPos + imageWidth - 1, topPos, leftPos + imageWidth, topPos + imageHeight, BORDER_COLOR);

        for (int slot = 0; slot < menu.slots.size(); slot++) {
            int x = leftPos + menu.slots.get(slot).x - 1;
            int y = topPos + menu.slots.get(slot).y - 1;
            graphics.fill(x, y, x + 18, y + 18, BORDER_COLOR);
            graphics.fill(x + 1, y + 1, x + 17, y + 17, SLOT_COLOR);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, 0xE8ECF4, false);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xA9B5CC, false);
    }

    private void changePage(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    private void renderStoredAmounts(GuiGraphics graphics) {
        for (int index = 0; index < StorageRingMenu.VAULT_SLOT_COUNT; index++) {
            ItemStack stack = menu.slots.get(index).getItem();
            CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
            if (customData == null || !customData.contains(StorageRingMenu.DISPLAY_AMOUNT_KEY)) {
                continue;
            }
            long amount = customData.copyTag().getLong(StorageRingMenu.DISPLAY_AMOUNT_KEY);
            if (amount <= 0L) {
                continue;
            }
            int x = leftPos + menu.slots.get(index).x;
            int y = topPos + menu.slots.get(index).y;
            String displayedAmount = menu.displaysInfiniteAmounts()
                    ? StorageRingMenu.INFINITE_AMOUNT_DISPLAY
                    : compactAmount(amount);
            graphics.renderItemDecorations(font, stack, x, y, displayedAmount);
        }
    }

    private static String compactAmount(long amount) {
        if (amount < 1_000L) {
            return Long.toString(amount);
        }
        long divisor = 1L;
        int suffix = 0;
        while (amount / divisor >= 1_000L && suffix + 1 < COUNT_SUFFIXES.length) {
            divisor *= 1_000L;
            suffix++;
        }
        long whole = amount / divisor;
        if (whole >= 100L) {
            return whole + COUNT_SUFFIXES[suffix];
        }
        long decimal = amount % divisor / (divisor / 10L);
        return decimal == 0L
                ? whole + COUNT_SUFFIXES[suffix]
                : whole + "." + decimal + COUNT_SUFFIXES[suffix];
    }
}
