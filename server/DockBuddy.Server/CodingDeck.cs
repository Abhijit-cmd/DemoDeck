namespace DockBuddy.Server;

/// <summary>Shortcuts for the Windows editor and a launch routine for its workspace.</summary>
internal static class CodingDeck
{
    internal static DeckPage Create(string? workspace = null)
    {
        var local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        var code = FindInstalled(
            Path.Combine(local, "Programs", "Microsoft VS Code", "Code.exe"),
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Microsoft VS Code", "Code.exe"))
            ?? "code.cmd";
        var discord = FindInstalled(Path.Combine(local, "Discord", "Discord.exe"));
        var discordUpdater = discord is null ? FindInstalled(Path.Combine(local, "Discord", "Update.exe")) : null;
        var terminal = FindInstalled(Path.Combine(local, "Microsoft", "WindowsApps", "wt.exe"));
        var directory = workspace is null ? null : Path.GetFullPath(workspace);
        var codeArgs = directory is null ? null : QuoteDirectory(directory);
        var terminalArgs = directory is null ? null : terminal is not null
            ? $"-d {QuoteDirectory(directory)}"
            : $"-NoExit -Command \"Set-Location -LiteralPath '{directory.Replace("'", "''")}'\"";

        var page = new DeckPage
        {
            Name = "Coding",
            Widgets = DeckLayout.DefaultWidgets(),
            Buttons = new()
            {
                Button("VS Code", "code", "#1785C5", "open", code, codeArgs),
                Button("Discord", "discord", "#5865F2", "open", discord ?? discordUpdater ?? "https://discord.com/app",
                    discordUpdater is null ? null : "--processStart Discord.exe"),
                Button("Terminal", "terminal", "#248A77", "keys", "ctrl+backtick"),
                Button("Quick Open", "file", "#A57044", "keys", "ctrl+p"),
                Button("Command Palette", "palette", "#8C568B", "keys", "ctrl+shift+p"),
                Button("Search", "search", "#3973A5", "keys", "ctrl+shift+f"),
                Macro("Workspace", "folder", "#A57044",
                    new MacroStep { Type = "open", Value = code, Args = codeArgs, DelayMs = 300 },
                    new MacroStep { Type = "open", Value = terminal ?? "powershell.exe", Args = terminalArgs }),
                Macro("Save All", "save", "#248A77",
                    new MacroStep { Value = "ctrl+k", DelayMs = 120 },
                    new MacroStep { Value = "s" }),
                Button("Format", "format", "#3973A5", "keys", "shift+alt+f"),
                Button("Source Control", "git", "#A57044", "keys", "ctrl+shift+g"),
                Button("Run / Debug", "debug", "#A35862", "keys", "f5"),
                Button("Build Task", "chip", "#8C568B", "keys", "ctrl+shift+b"),
                Button("Lock PC", "lock", "#6D4C41", "system", "lock"),
                Button("Task Mgr", "chip", "#546E7A", "keys", "ctrl+shift+esc"),
                Button("Sleep", "sleep", "#5E35B1", "system", "sleep")
            }
        };
        page.Widgets.First(widget => widget.Kind == "media").Visible = true;
        DeckLayout.Place(page);
        return page;
    }

    private static string? FindInstalled(params string[] paths)
        => paths.FirstOrDefault(File.Exists);

    private static string QuoteDirectory(string path)
    {
        // A separator just before the closing quote needs to be escaped for Windows argument parsing.
        path = Path.TrimEndingDirectorySeparator(path);
        return path.EndsWith('\\') ? $"\"{path}\\\"" : $"\"{path}\"";
    }

    private static DeckButton Button(string label, string icon, string color, string type, string value, string? args = null)
        => new() { Label = label, Icon = icon, Color = color, Type = type, Value = value, Args = args };

    private static DeckButton Macro(string label, string icon, string color, params MacroStep[] steps)
        => new() { Label = label, Icon = icon, Color = color, Type = "macro", Steps = steps.ToList() };
}
