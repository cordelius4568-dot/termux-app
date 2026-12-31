# Changes applied to the downloaded termux-x11 sources before building. Usage: x11-patch.py <dir>
import sys
D = sys.argv[1] + '/lorie/src/main/java/com/termux/x11/'
def sub(f, old, new):
    s = open(D + f).read()
    assert s.count(old) == 1, 'x11-patch: %s degismis: %s' % (f, old)
    open(D + f, 'w').write(s.replace(old, new))

sub('LorieView.java', 'public boolean sendKeyEvent(int scanCode, int keyCode, boolean keyDown) { return sendKeyEvent(mNativeContext, scanCode, keyCode, keyDown); }',
'''public boolean sendKeyEvent(int scanCode, int keyCode, boolean keyDown) {
        if (keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT) quitCtrl = keyDown;
        if (keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT) quitAlt = keyDown;
        if (keyCode == KeyEvent.KEYCODE_G && keyDown && quitCtrl && quitAlt) { quitX11(); return true; }
        return sendKeyEvent(mNativeContext, scanCode, keyCode, keyDown);
    }
    private boolean quitCtrl, quitAlt;
    // Ctrl+Alt+G: ask the host app to stop the X server (same request file as "x11 stop").
    private void quitX11() {
        quitCtrl = quitAlt = false;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(getContext().getFilesDir(), "alpine/tmp/.x11-request"))) {
            out.write("stop\\n".getBytes(UTF_8));
        } catch (java.io.IOException e) {
            android.util.Log.e("LorieView", "Failed to request X11 stop", e);
        }
    }''')
sub('LorieView.java', 'public void sendTextEvent(byte[] text) { sendTextEvent(mNativeContext, text); }',
'''public void sendTextEvent(byte[] text) {
        if (quitCtrl && quitAlt && text.length == 1 && (text[0] == 'g' || text[0] == 'G')) { quitX11(); return; }
        sendTextEvent(mNativeContext, text);
    }''')
# The X11 screen shares the terminal's task now: closing it must not close the terminal.
sub('LorieApp.java', 'activity.finishAffinity();', 'activity.finish();')

# Waiting screen: only the text "loading....", no logo or buttons.
X = sys.argv[1] + '/lorie/src/main/res/layout/main_activity.xml'
s = open(X).read()
for view in ('x11_image', 'preferences_button', 'displays_button', 'help_button', 'exit_button'):
    old = 'android:id="@+id/%s"' % view
    assert s.count(old) == 1, 'x11-patch: ' + view
    s = s.replace(old, old + '\n                    android:visibility="gone"')
old = 'android:text="@string/not_connected"'
assert s.count(old) == 1, 'x11-patch: not_connected'
open(X, 'w').write(s.replace(old, 'android:text="loading...."'))
sub('LorieApp.java', '.setContentTitle("Termux:X11")', '.setContentTitle("AlpineX11")')
D = sys.argv[1] + '/lorie/src/main/res/values/'
sub('strings.xml', '<!ENTITY TERMUX_X11_APP_NAME "Termux:X11">', '<!ENTITY TERMUX_X11_APP_NAME "AlpineX11">')
