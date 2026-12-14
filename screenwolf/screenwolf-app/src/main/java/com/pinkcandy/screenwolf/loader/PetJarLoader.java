package com.pinkcandy.screenwolf.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 从独立 jar 加载宠物。
 *
 * <h2>jar 约定</h2>
 * <pre>
 * demo_wolf.jar
 * ├── pet.properties          # UTF-8，必需
 * ├── icon.png                # 可选，宠物列表图标
 * ├── assets/animations/
 * │   ├── default.png         # 精灵表：水平排列的帧
 * │   ├── focus.png
 * │   ├── drag.png
 * │   ├── dizzy.png
 * │   ├── touch.png
 * │   └── rest.png
 * └── com/.../MyPet.class     # 可选，自定义代码
 * </pre>
 *
 * <p>也可以继续使用帧图片目录：{@code assets/animations/default/0001.png}、
 * {@code assets/animations/focus/0001.png} 等。精灵表默认按水平单行解释，
 * 帧尺寸等于精灵表高度；需要多行或非方形帧时增加
 * {@code anim.<动画名>.frameWidth / frameHeight / columns / rows / frames}。</p>
 *
 * <p>{@code pet.properties}：</p>
 * <pre>
 * schema=2
 * id=demo_wolf
 * name=小灰狼
 * version=2.0.0
 * author=pinkcandy
 * main=com.example.MyPet          # 可省略，省略时使用 BasicPet
 * scale=4
 * defaultAnimation=default
 * fps=8
 * animations=assets/animations
 * anim.default.fps=8
 * anim.dizzy.loop=true
 * anim.default.frameWidth=64
 * anim.default.frameHeight=64
 * anim.default.columns=9
 * </pre>
 */
public final class PetJarLoader {
    /** 加载一个宠物 jar。失败时抛出带用户可读消息的异常。 */
    public LoadedPet load(Path jarPath) throws PetLoadException {
        Path jarFile = jarPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(jarFile)) {
            throw new PetLoadException(jarFile.getFileName() + "：文件不存在");
        }
        try (JarPetSource source = new JarPetSource(jarFile)) {
            return PetLoader.load(source);
        } catch (IOException e) {
            throw new PetLoadException(jarFile.getFileName() + "：读取失败（" + e.getMessage() + "）", e);
        }
    }
}
