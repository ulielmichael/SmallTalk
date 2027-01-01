package mu.smalltalk.Pages;

import java.io.IOException;
import java.util.List;

import com.vaadin.flow.component.avatar.Avatar;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.component.upload.receivers.MemoryBuffer;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import mu.smalltalk.Services.UserService;
import mu.smalltalk.entitis.User;

/** The user's own name, bio, picture and password. */
@Route("profile")
@PageTitle("Profile | SmallTalk")
public class ProfilePage extends VerticalLayout implements BeforeEnterObserver {

    private final UserService userService;
    private final Avatar avatar = new Avatar();
    private String userId;

    public ProfilePage(UserService userService) {
        this.userService = userService;
        setPadding(false);
        setSpacing(false);
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        User user = UserService.getAuthenticatedUser();
        if (user == null) {
            event.forwardTo(LoginPage.class);
        } else if (getComponentCount() == 0) {
            userId = user.getEmail();
            build(userService.getUser(userId));
        }
    }

    private void build(User user) {
        avatar.setName(user.getFullName());
        showPicture();

        TextField name = new TextField("Full name", user.getFullName(), "");
        name.setMaxLength(60);
        TextArea bio = new TextArea("Bio", user.getBio(), "");
        bio.setMaxLength(UserService.MAX_BIO_LENGTH);
        Button save = new Button("Save profile", e -> attempt("Profile saved", () -> {
            User updated = userService.updateProfile(userId, name.getValue(), bio.getValue());
            userService.refreshSession(updated);
            avatar.setName(updated.getFullName());
        }));
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

        PasswordField current = new PasswordField("Current password");
        PasswordField replacement = new PasswordField("New password");
        replacement.setHelperText("At least " + UserService.MIN_PASSWORD_LENGTH + " characters");
        Button change = new Button("Change password", e -> attempt("Password changed", () -> {
            userService.changePassword(userId, current.getValue(), replacement.getValue());
            current.clear();
            replacement.clear();
        }));

        Div card = new Div(new H2("Profile"), avatar, createUpload(), name, bio, save,
                new H3("Password"), current, replacement, change);
        card.addClassName("st-profile");
        add(new NavBar("profile"), card);
    }

    private Upload createUpload() {
        MemoryBuffer buffer = new MemoryBuffer();
        Upload upload = new Upload(buffer);
        upload.setUploadButton(new Button("Change picture"));
        upload.setDropAllowed(false);
        upload.setAcceptedFileTypes("image/png", "image/jpeg", "image/gif", "image/webp");
        upload.setMaxFileSize(UserService.MAX_PICTURE_BYTES);
        upload.addFileRejectedListener(e -> showError(e.getErrorMessage()));
        upload.addSucceededListener(e -> {
            attempt("Picture saved", () -> {
                try {
                    userService.savePicture(userId, e.getMIMEType(), buffer.getInputStream().readAllBytes());
                } catch (IOException ex) {
                    throw new IllegalArgumentException("The picture could not be read");
                }
                showPicture();
            });
            upload.clearFileList();
        });
        return upload;
    }

    private void showPicture() {
        String type = userService.getPictureTypes(List.of(userId)).get(userId);
        if (type != null) {
            avatar.setImageResource(Chatpage.pictureOf(userService, userId, type));
        }
    }

    private static void attempt(String success, Runnable action) {
        try {
            action.run();
            Notification.show(success, 2500, Notification.Position.TOP_CENTER)
                    .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
        } catch (IllegalArgumentException e) {
            showError(e.getMessage());
        }
    }

    private static void showError(String text) {
        Notification.show(text, 4000, Notification.Position.TOP_CENTER)
                .addThemeVariants(NotificationVariant.LUMO_ERROR);
    }
}
