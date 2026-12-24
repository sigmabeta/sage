import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

/** Sends mouse and keyboard input to the display, as check-desktop-image.sh's --input describes. */
public class DriveInput {
    public static void main(String[] args) throws Exception {
        var robot = new Robot();
        robot.setAutoDelay(40);
        for (String step : args[0].split(";")) {
            String[] parts = step.strip().split(" ", 2);
            String value = parts.length > 1 ? parts[1] : "";
            switch (parts[0]) {
                case "click" -> {
                    String[] position = value.split(",");
                    robot.mouseMove(Integer.parseInt(position[0].strip()), Integer.parseInt(position[1].strip()));
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                    robot.delay(300);
                }
                case "type" -> value.chars().forEach(character -> type(robot, (char) character));
                case "key" -> press(robot, KeyEvent.class.getField("VK_" + value.strip()).getInt(null));
                case "wait" -> Thread.sleep((long) (Double.parseDouble(value) * 1000));
                default -> throw new IllegalArgumentException("unknown step: " + step);
            }
        }
        System.exit(0); // AWT's own threads would keep the process alive.
    }

    private static void type(Robot robot, char character) {
        boolean shift = Character.isUpperCase(character);
        if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
        press(robot, KeyEvent.getExtendedKeyCodeForChar(character));
        if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
    }

    private static void press(Robot robot, int key) {
        robot.keyPress(key);
        robot.keyRelease(key);
    }
}
