package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.view.PetMenuActions;

/**
 * 宠物右键菜单组件
 *
 * <p>右键点击宠物时通过视图显示标准菜单，并把菜单动作连接到跟随我、气泡与信息窗口。</p>
 */
public final class ContextMenuFeature implements PetFeature {
    // 跟随我组件
    private final FollowFeature follow;
    // 气泡组件
    private final BubbleFeature bubble;
    // 所属宠物
    private AbstractPet pet;

    /**
     * 创建右键菜单组件
     * 传入需要连接的跟随我与气泡组件，便于菜单动作调用它们
     */
    public ContextMenuFeature(FollowFeature follow, BubbleFeature bubble) {
        this.follow = follow;
        this.bubble = bubble;
    }

    @Override
    public void attach(AbstractPet pet) {
        this.pet = pet;
    }

    /**
     * 右键点击时显示宠物菜单
     */
    @Override
    public void onClicked(PetEvent.Clicked event) {
        if (event.button() != PetEvent.Button.SECONDARY) {
            return;
        }
        pet.view().showPetMenu(new PetMenuActions() {
            @Override
            public void toggleFollow() {
                if (follow != null) {
                    follow.toggleFollow();
                }
            }

            @Override
            public void openBubbleSettings() {
                if (bubble != null) {
                    bubble.openSettings();
                }
            }

            @Override
            public void openInfo() {
                pet.view().showPetInfo(pet.descriptor(), pet.featureConfig(), pet.featureStorage());
            }
        });
    }
}
