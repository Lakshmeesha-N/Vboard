using System;
using System.Windows;

namespace VboardDesktop.Ui;

/// <summary>Account window. View only: shows signed-out or the account, never calls the backend.</summary>
public partial class AccountWindow : Window
{
    public event Action? SignInClicked;
    public event Action? SignOutClicked;
    public event Action? CloseClicked;

    public AccountWindow()
    {
        InitializeComponent();
        SignInButton.Click += (_, _) => SignInClicked?.Invoke();
        SignOutButton.Click += (_, _) => SignOutClicked?.Invoke();
        CloseButton.Click += (_, _) => CloseClicked?.Invoke();
    }

    public void ShowSignedOut()
    {
        NoteText.Visibility = Visibility.Collapsed;
        AccountPanel.Visibility = Visibility.Collapsed;
        SignedOutPanel.Visibility = Visibility.Visible;
    }

    public void ShowAccount(Api.MeView view)
    {
        NoteText.Visibility = Visibility.Collapsed;
        SignedOutPanel.Visibility = Visibility.Collapsed;
        NameText.Text = view.Name;
        EmailText.Text = view.Email;
        PlanText.Text = view.Plan;
        VoiceText.Text = view.VoiceLine;
        StreakText.Text = view.StreakLine;
        AccountPanel.Visibility = Visibility.Visible;
    }

    public void ShowBusy()
    {
        NoteText.Text = Config.AppConfig.WorkingNote;
        NoteText.Visibility = Visibility.Visible;
    }

    public void ShowNote(string text)
    {
        NoteText.Text = text;
        NoteText.Visibility = Visibility.Visible;
    }
}
