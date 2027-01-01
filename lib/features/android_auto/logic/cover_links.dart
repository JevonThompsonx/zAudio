import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:crypto/crypto.dart';
import 'package:flutter/foundation.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';
import 'package:zaudio/app/config/constants.dart';

const _coversAuthority =
    '${kDebugMode ? debugApplicationId : applicationId}.covers';

/// CoverLinks.kt reads it under the same name.
const coverKeyName = 'cover_links.key';

String _newKey() {
  final random = Random.secure();
  return base64Url.encode([for (var i = 0; i < 32; i++) random.nextInt(256)]);
}

String _key = _newKey();

/// Loads the key that signs cover links, or makes one. It stays the same, as
/// Android Auto may ask again for a link from before a restart.
Future<void> setupCoverLinks() async {
  final dir = await getApplicationDocumentsDirectory();
  final file = File(p.join(dir.path, coverKeyName));
  if (file.existsSync()) {
    final saved = await file.readAsString();
    if (saved.length == _key.length) {
      _key = saved;
      return;
    }
  }
  await file.writeAsString(_key, flush: true);
}

/// A link for other apps, such as Android Auto, to the cover at [url]. Every app
/// can ask CoversContentProvider, so it opens only what is signed here.
Uri wrapContentUri(Uri url) {
  final source = base64Url
      .encode(utf8.encode(url.toString()))
      .replaceAll('=', '');
  final signature = Hmac(
    sha256,
    utf8.encode(_key),
  ).convert(utf8.encode(source));
  return Uri.parse('content://$_coversAuthority/$source/$signature');
}
