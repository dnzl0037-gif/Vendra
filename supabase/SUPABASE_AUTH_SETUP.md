# VENDRA Supabase Email Verification & Recovery Setup

This cloud environment has no Supabase Management API token or CLI access, so apply the following settings once in your Supabase Dashboard for project **`vvpgexianmenycsqayur`**.

## 1. Enable Mandatory Email Confirmation
1. Open **Authentication → Providers → Email**.
2. Turn **ON** **Enable Email provider**.
3. Turn **ON** **Confirm email** (do **not** disable it).
4. Set minimum password length to **8** (matches `AuthValidation.MIN_PASSWORD_LENGTH = 8`).

## 2. Configure Deep-Link Redirect URL
1. Open **Authentication → URL Configuration**.
2. Under **Redirect URLs**, confirm this exact URL is listed:
   ```text
   com.aistudio.vendra.bzklmq://auth/callback
   ```
3. (Optional) Set **Site URL** to your official web landing URL or `com.aistudio.vendra.bzklmq://auth/callback` if mobile-only.

## 3. Paste VENDRA-Branded Email Templates
Open **Authentication → Email Templates**:
1. **Confirm signup**
   - Subject: `Verify your VENDRA email address`
   - Body: paste the full contents of `supabase/email-templates/confirm-signup.html`.
2. **Reset password**
   - Subject: `Reset your VENDRA password`
   - Body: paste the full contents of `supabase/email-templates/reset-password.html`.

Both templates use `{{ .ConfirmationURL }}` (HTTPS) so Gmail, Outlook, and Apple Mail always render clickable buttons, and Supabase validates the single-use token before redirecting to `com.aistudio.vendra.bzklmq://auth/callback`.

## 4. Production SMTP & Rate Limits
- Default Supabase built-in email sending is strictly rate-limited (intended only for development/testing).
- For production users, configure a custom SMTP provider under **Project Settings → Auth → SMTP Settings** (for example Resend, Postmark, SendGrid, or Brevo) with verified SPF/DKIM records.
- Confirm email rate limits align with the app's **60-second** client-side resend cooldown.

## 5. Security Checklist
- Keep `SUPABASE_ANON_KEY` (public anon/publishable key) in **AI Studio Secrets** and **GitHub Actions Secrets**.
- **Never** add `service_role`, `sb_secret_*`, or Google Client Secrets to Android code, `.env.example`, or GitHub.
