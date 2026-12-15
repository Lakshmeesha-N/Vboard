using System;
using System.Text.Json;

namespace VboardDesktop.Api;

/// <summary>One spoken-text result: what to type, what to do with a selection.
/// Status mirrors HTTP. Shared by the normal and the live road so both read
/// the action the same way.</summary>
internal sealed class VoiceResult
{
    public string? Text;
    public string? Action;
    public string? Find;
    public int Which;
    public string? FailNote;
    public int Status;

    public static VoiceResult Fail(int status, string? note)
    {
        return new VoiceResult { Status = status, FailNote = note };
    }

    public static void ReadAction(JsonElement action, VoiceResult into)
    {
        try
        {
            if (action.ValueKind == JsonValueKind.Null)
            {
                return;
            }

            if (action.TryGetProperty("text", out var textProp) && textProp.ValueKind == JsonValueKind.String)
            {
                into.Text = textProp.GetString();
            }

            if (action.TryGetProperty("action", out var actionProp) && actionProp.ValueKind == JsonValueKind.String)
            {
                into.Action = actionProp.GetString();
            }

            if (action.TryGetProperty("find", out var findProp) && findProp.ValueKind == JsonValueKind.String)
            {
                into.Find = findProp.GetString();
            }

            if (action.TryGetProperty("which", out var whichProp) && whichProp.ValueKind == JsonValueKind.Number)
            {
                try
                {
                    into.Which = whichProp.GetInt32();
                }
                catch
                {
                }
            }
        }
        catch
        {
        }
    }
}
