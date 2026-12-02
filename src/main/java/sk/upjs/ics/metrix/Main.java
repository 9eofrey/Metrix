package sk.upjs.ics.metrix;

import atlantafx.base.theme.PrimerDark;
import javafx.application.Application;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Main extends Application {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    @Override
    public void start(Stage stage) {
        log.info("Starting MetriX application");
        Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());

        var title = new Label("MetriX — Home Lab & System Monitor");
        title.getStyleClass().add("title-2");

        var subtitle = new Label("It works!");
        subtitle.getStyleClass().add("text-muted");

        var root = new VBox(12, title, subtitle);
        root.setAlignment(Pos.CENTER);

        var scene = new Scene(root, 960, 600);
        stage.setTitle("MetriX");
        stage.setMinWidth(800);
        stage.setMinHeight(520);
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        log.info("Shutting down MetriX application");
        Factory.INSTANCE.shutdown();
    }

    public static void main(String[] args) {
        launch(args);
    }
}