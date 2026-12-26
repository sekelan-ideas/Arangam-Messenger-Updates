# Store Release & Production Deployment Guide (v2.15.2)

## 1. Free TURN Relay (Recommended for Mobile 4G/5G Calls)
1. Create a free Cloudflare account and enable **Cloudflare Calls TURN** (1 TB/month free).
2. Create a TURN Key ID + API Token in the Cloudflare dashboard.
3. Set the secrets in Supabase and deploy the `turn-credentials` Edge Function:
   ```bash
   supabase secrets set CLOUDFLARE_TURN_KEY_ID=<your-key-id>
   supabase secrets set CLOUDFLARE_TURN_API_TOKEN=<your-api-token>
   supabase functions deploy turn-credentials
   ```

## 2. Microsoft Store (Windows — Free Individual Developer Account)
1. Register for free ($0) at https://storedeveloper.microsoft.com/ and reserve your app name in Partner Center.
2. Copy your **Package/Identity/Name**, **Package/Identity/Publisher**, and **PublisherDisplayName** from Partner Center -> Product Identity.
3. Build the Store `.appx` package directly using `electron-builder` (uses `build/appx/*.png` logos automatically):
   ```powershell
   npm install
   $env:STORE_IDENTITY_NAME="<IdentityName>"
   $env:STORE_PUBLISHER="CN=<PublisherGUID>"
   $env:STORE_PUBLISHER_DISPLAY_NAME="<YourPublisherDisplayName>"
   npm run dist:store
   ```
4. Upload `dist\Sangam-1.0.0-Store.appx` to Partner Center (Microsoft signs Store packages automatically; no paid code-signing certificate is required).

## 3. Google Play Store (Android AAB)
1. Build a signed Android App Bundle: `./gradlew bundleRelease`
2. Upload `app/build/outputs/bundle/release/app-release.aab` to Google Play Console.
3. Link `docs/PRIVACY_POLICY.html` in Play Console -> App content -> Privacy policy.
