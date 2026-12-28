using System.Security.Cryptography;

namespace Lotto.Application.Services;

/// <summary>
/// Generates cryptographic 4-digit confirmation codes (1000..9999).
/// Replaces legacy Module1.Rand4Digit which generated 3-4 digits (100..9999).
/// </summary>
public sealed class ConfirmationTokenService
{
    public string GenerateFourDigitCode() =>
        RandomNumberGenerator.GetInt32(1000, 10000).ToString("D4");

    public bool Verify(string? expected, string? entered)
    {
        if (string.IsNullOrWhiteSpace(expected) || string.IsNullOrWhiteSpace(entered))
            return false;

        return string.Equals(expected.Trim(), entered.Trim(), StringComparison.Ordinal);
    }
}
