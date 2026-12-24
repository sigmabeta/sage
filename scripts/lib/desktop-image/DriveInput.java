import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

/** Sends mouse and keyboard input to the display, as check-desktop-image.sh's --input describes. */
public class DriveInput {
    /** The keys of a US keyboard, Xvfb's layout, by what they type alone and with shift. A key's code is its first character. */
    private static final String PLAIN = "`1234567890-=[]\\;',./ abcdefghijklmnopqrstuvwxyz";
    private static final String SHIFTED = "~!@#$%^&*()_+{}|:\"<>? ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private interface Step {
        void run(Robot robot) throws Exception;
    }

    public static void main(String[] args) throws Exception {
        var steps = new ArrayList<Step>();
        try {
            // All of it first, so that a mistake is found before anything is sent.
            for (String step : split(args[0])) steps.add(parse(step));
        } catch (IllegalArgumentException mistake) {
            System.out.println(mistake.getMessage());
            System.exit(1);
        }
        var robot = new Robot();
        robot.setAutoDelay(40);
        for (Step step : steps) step.run(robot);
        System.exit(0); // AWT's own threads would keep the process alive.
    }

    /** The steps between semicolons, with \; and \\ still escaped. */
    private static List<String> split(String steps) {
        var found = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < steps.length(); i++) {
            if (steps.charAt(i) == '\\') {
                i++;
            } else if (steps.charAt(i) == ';') {
                found.add(steps.substring(start, i));
                start = i + 1;
            }
        }
        found.add(steps.substring(start));
        return found;
    }

    private static Step parse(String step) {
        String[] parts = step.stripLeading().split(" ", 2);
        String value = parts.length > 1 ? parts[1] : "";
        try {
            switch (parts[0].strip()) {
                case "click": {
                    String[] position = value.split(",");
                    int x = Integer.parseInt(position[0].strip()), y = Integer.parseInt(position[1].strip());
                    return robot -> {
                        robot.mouseMove(x, y);
                        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                        robot.delay(300);
                    };
                }
                case "type": {
                    String text = unescape(value);
                    for (char character : text.toCharArray()) {
                        if (PLAIN.indexOf(character) < 0 && SHIFTED.indexOf(character) < 0) {
                            throw new IllegalArgumentException(
                                "can't type '" + character + "', only the printable ASCII characters: " + step.strip());
                        }
                    }
                    return robot -> {
                        for (char character : text.toCharArray()) type(robot, character);
                    };
                }
                case "key": {
                    int key = KeyEvent.class.getField("VK_" + value.strip()).getInt(null);
                    return robot -> press(robot, key);
                }
                case "wait": {
                    long millis = (long) (Double.parseDouble(value) * 1000);
                    return robot -> Thread.sleep(millis);
                }
                default:
                    throw new IllegalArgumentException("unknown step: " + step.strip());
            }
        } catch (ReflectiveOperationException | NumberFormatException | ArrayIndexOutOfBoundsException mistake) {
            throw new IllegalArgumentException("not a valid step: " + step.strip());
        }
    }

    private static String unescape(String text) {
        var plain = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (character == '\\') {
                i++;
                if (i == text.length() || text.charAt(i) != ';' && text.charAt(i) != '\\') {
                    throw new IllegalArgumentException("a \\ to type is written \\\\, and a ; is written \\;: type " + text);
                }
                character = text.charAt(i);
            }
            plain.append(character);
        }
        return plain.toString();
    }

    private static void type(Robot robot, char character) {
        int key = PLAIN.indexOf(character);
        if (key >= 0) {
            press(robot, keyCode(key));
        } else {
            robot.keyPress(KeyEvent.VK_SHIFT);
            press(robot, keyCode(SHIFTED.indexOf(character)));
            robot.keyRelease(KeyEvent.VK_SHIFT);
        }
    }

    private static int keyCode(int index) {
        return KeyEvent.getExtendedKeyCodeForChar(PLAIN.charAt(index));
    }

    private static void press(Robot robot, int key) {
        robot.keyPress(key);
        robot.keyRelease(key);
    }
}
