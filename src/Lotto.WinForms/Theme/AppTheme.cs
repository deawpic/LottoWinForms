using System.Drawing;

namespace Lotto.WinForms.Theme;

/// <summary>
/// Centralized WinForms theme tokens (colors, Thai-safe fonts, spacing).
/// </summary>
public static class AppTheme
{
    public static readonly Color NavBackground = Color.FromArgb(24, 34, 53);
    public static readonly Color NavActive = Color.FromArgb(37, 99, 235);
    public static readonly Color NavHover = Color.FromArgb(40, 55, 82);
    public static readonly Color NavText = Color.FromArgb(236, 240, 247);
    public static readonly Color HeaderBackground = Color.White;
    public static readonly Color ContentBackground = Color.FromArgb(244, 246, 250);
    public static readonly Color CardBackground = Color.White;
    public static readonly Color BorderSubtle = Color.FromArgb(220, 226, 235);
    public static readonly Color Primary = Color.FromArgb(37, 99, 235);
    public static readonly Color Success = Color.FromArgb(22, 128, 60);
    public static readonly Color Danger = Color.FromArgb(185, 28, 28);
    public static readonly Color Warning = Color.FromArgb(180, 83, 9);
    public static readonly Color FocusHighlight = Color.FromArgb(255, 249, 196);
    public static readonly Color TextPrimary = Color.FromArgb(20, 27, 40);
    public static readonly Color TextMuted = Color.FromArgb(94, 108, 132);
    public static readonly Color Formula1Color = Color.FromArgb(37, 99, 235);
    public static readonly Color Formula2Color = Color.FromArgb(22, 163, 74);
    public static readonly Color Formula3Color = Color.FromArgb(234, 88, 12);

    public static Font CreateFont(float size, FontStyle style = FontStyle.Regular) =>
        new("Segoe UI", size, style);

    public static Font TitleFont { get; } = new("Segoe UI", 17f, FontStyle.Bold);
    public static Font SectionFont { get; } = new("Segoe UI", 12.5f, FontStyle.Bold);
    public static Font BodyFont { get; } = new("Segoe UI", 11.5f, FontStyle.Regular);
    public static Font BoldFont { get; } = new("Segoe UI", 11.5f, FontStyle.Bold);
    public static Font MonoFont { get; } = new("Consolas", 11.5f, FontStyle.Regular);
}
