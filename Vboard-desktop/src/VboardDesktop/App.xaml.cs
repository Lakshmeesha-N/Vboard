using VboardDesktop.Config;
using VboardDesktop.Core;
using VboardDesktop.Ui;

namespace VboardDesktop;

/// <summary>Starts the tray, shows no big window. Every error is a short sentence.</summary>
public partial class App : System.Windows.Application
{
    private TrayIcon? _tray;
    private HotkeyPopup? _popup;
    private IHotkey? _hotkey;
    private bool _listening;

    private void OnStartup(object sender, System.Windows.StartupEventArgs e)
    {
        try
        {
            _tray = new TrayIcon();
            _tray.SettingsClicked += () => System.Windows.MessageBox.Show(AppConfig.SettingsSoon, "Vboard");
            _tray.SignOutClicked += () => System.Windows.MessageBox.Show(AppConfig.NotSignedIn, "Vboard");
            _tray.QuitClicked += () =>
            {
                _hotkey?.Dispose();
                _popup?.Close();
                _tray?.Dispose();
                Shutdown();
            };

            _popup = new HotkeyPopup();
            _popup.ShowText(AppConfig.RunningNote);
            _tray.TestClicked += () => _popup?.ShowText(AppConfig.ListeningNote);
            _hotkey = new WindowsHotkey();
            if (!_hotkey.Start())
            {
                _popup.ShowText(AppConfig.HotkeyInUse);
            }
            else
            {
                _hotkey.Pressed += OnHotkeyPressed;
            }
        }
        catch
        {
            System.Windows.MessageBox.Show("Could not start Vboard.", "Vboard");
            Shutdown();
        }
    }

    private void OnHotkeyPressed()
    {
        try
        {
            _listening = !_listening;
            _popup?.ShowText(_listening ? AppConfig.ListeningNote : AppConfig.StoppedNote);
        }
        catch
        {
        }
    }
}
