package mu.smalltalk.Pages;

import com.vaadin.flow.component.dependency.StyleSheet;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Nav;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;

import mu.smalltalk.Services.UserService;
import mu.smalltalk.entitis.User;

/** The top navigation bar, shared by all pages. Its links depend on whether the user is logged in. */
@StyleSheet("context://styles/smalltalk.css")
public class NavBar extends HorizontalLayout {

    /** @param currentPage the route of the page that shows the bar, for highlighting */
    public NavBar(String currentPage) {
        addClassName("st-navbar");
        setWidthFull();
        setSpacing(false);
        setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        setAlignItems(FlexComponent.Alignment.CENTER);

        Image logo = new Image("images/live-chat.png", "");
        logo.setHeight("40px");
        Anchor home = new Anchor("/", logo, new H3("SmallTalk"));
        home.addClassName("st-logo");

        Nav links = new Nav();
        links.addClassName("st-nav-links");
        Anchor newApp = new Anchor("/app/", "New app");
        newApp.setRouterIgnore(true);
        links.add(newApp);
        User user = UserService.getAuthenticatedUser();
        if (currentPage.isEmpty()) {
            links.add(section("features", "Features"), section("security", "Security"),
                    section("technology", "Technology"), section("about", "About"));
        } else {
            links.add(page("", "Home", currentPage));
        }
        if (user != null) {
            Anchor name = page("profile", user.getFullName(), currentPage);
            name.addClassName("st-nav-user");
            links.add(page("chat", "Chat", currentPage), page("logout", "Logout", currentPage), name);
        } else {
            links.add(page("login", "Login", currentPage), page("signup", "Signup", currentPage));
        }
        add(home, links);
    }

    private static Anchor page(String route, String text, String currentPage) {
        Anchor link = new Anchor("/" + route, text);
        if (route.equals(currentPage)) {
            link.getElement().setAttribute("aria-current", "page");
        }
        return link;
    }

    private static Anchor section(String id, String text) {
        Anchor link = new Anchor("#" + id, text);
        link.addClassName("st-nav-section");
        return link;
    }
}
