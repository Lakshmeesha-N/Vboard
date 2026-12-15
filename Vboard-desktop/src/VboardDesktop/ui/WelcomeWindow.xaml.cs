using System;
using System.Windows;

namespace VboardDesktop.Ui;

/// <summary>First-run welcome. View only: shows the sign-in button, never calls the backend.</summary>
public partial class WelcomeWindow : Window
{
    public event Action? SignInClicked;

    public WelcomeWindow()
    {
        InitializeComponent();
        SignInButton.Click += (_, _) => SignInClicked?.Invoke();
    }

    public void ShowBusy()
    {
        NoteText.Text = Config.AppConfig.WorkingNote;
        NoteText.Visibility = Visibility.Visible;
    }

    /// <summary>While the browser owns sign-in, hide fully; call with false to come back.</summary>
    public void SetBrowsing(bool browsing)
    {
        try
        {
            if (browsing)
            {
                Topmost = false;
                Hide();
            }
            else
            {
                Show();
                Activate();
                Topmost = true;
            }
        }
        catch
        {
        }
    }

    public void ShowNote(string text)
    {
        NoteText.Text = text;
        NoteText.Visibility = Visibility.Visible;
    }
}
