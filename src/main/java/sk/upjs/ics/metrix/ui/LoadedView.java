package sk.upjs.ics.metrix.ui;

import javafx.scene.Parent;

import java.util.Objects;

public record LoadedView(Parent root, DisposableController controller) {

    public LoadedView {
        Objects.requireNonNull(root, "View root cannot be null");
    }

    public static LoadedView of(Parent root) {
        return new LoadedView(root, null);
    }

    public void disposeSafely() {
        if (controller != null) {
            controller.dispose();
        }
    }
}