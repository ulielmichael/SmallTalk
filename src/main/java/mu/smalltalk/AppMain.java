package mu.smalltalk;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.component.page.Push;
import com.vaadin.flow.shared.ui.Transport;

// WEBSOCKET_XHR: the server pushes over WebSocket while clicks arrive as normal HTTP
// requests, which is needed to replace the session id at login.
@Push(transport = Transport.WEBSOCKET_XHR)
@SpringBootApplication
public class AppMain implements AppShellConfigurator {

    public static void main(String[] args) {
        SpringApplication.run(AppMain.class, args);
    }
}
