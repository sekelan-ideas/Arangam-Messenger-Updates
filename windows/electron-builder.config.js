// Builds two things:  npm run dist:setup  -> ArangamSetup.exe (for GitHub / friends)
//                     npm run dist:store  -> Arangam.appx   (upload to Microsoft Partner Center)
const wantsStore = process.argv.some((a) => a === 'appx');
const identityName = process.env.STORE_IDENTITY_NAME;
const publisher = process.env.STORE_PUBLISHER;                 // e.g. CN=XXXXXXXX-XXXX-...
const publisherDisplayName = process.env.STORE_PUBLISHER_DISPLAY_NAME;

if (wantsStore && !(identityName && publisher && publisherDisplayName)) {
  throw new Error(
    'Set STORE_IDENTITY_NAME, STORE_PUBLISHER and STORE_PUBLISHER_DISPLAY_NAME ' +
    '(Partner Center > your app > Product management > Product identity) before building the Store package.'
  );
}

module.exports = {
  appId: 'com.arangam.messenger.desktop',
  productName: 'Arangam',
  copyright: 'Copyright (c) Arangam',
  directories: { output: 'dist', buildResources: 'build' },
  files: ['main.js', 'preload.js', 'package.json', 'app/**/*', 'build/icon.ico', 'build/icon.png'],
  asar: true,
  asarUnpack: ['build/**'],
  win: { target: ['nsis'], icon: 'build/icon.ico', artifactName: 'Arangam-${version}-${arch}.${ext}' },
  nsis: {
    oneClick: false, perMachine: false, allowToChangeInstallationDirectory: true,
    createDesktopShortcut: true, createStartMenuShortcut: true, shortcutName: 'Arangam',
    artifactName: 'ArangamSetup-${version}.${ext}', deleteAppDataOnUninstall: true
  },
  appx: {
    identityName, publisher, publisherDisplayName,
    applicationId: 'Arangam', displayName: 'Arangam',
    backgroundColor: '#0E1315', showNameOnTiles: true, languages: ['en-US'],
    artifactName: 'Arangam-${version}-Store.${ext}'
  }
};
