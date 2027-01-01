/// Removes server addresses, IP addresses and the secrets in a link, such as the
/// code of a sign-in, so that a log can be shared.
String redactAddresses(String text) {
  var out = text.replaceAllMapped(
    RegExp(r'([?&#](?:code|state|[\w-]*token)=)[^&#\s]+', caseSensitive: false),
    (m) => '${m[1]}<secret>',
  );
  out = out.replaceAllMapped(
    RegExp(r'([a-zA-Z][a-zA-Z0-9+.-]*://)[^\s/?#<>"]+'),
    (m) => '${m[1]}<address>',
  );
  out = out.replaceAllMapped(
    RegExp(r'\b(?:\d{1,3}\.){3}\d{1,3}(?::\d{1,5})?\b'),
    (_) => '<address>',
  );
  out = out.replaceAllMapped(
    RegExp(r'\[[0-9a-fA-F:]{2,}\](?::\d{1,5})?'),
    (_) => '<address>',
  );
  out = out.replaceAllMapped(
    RegExp(r'\b(?![\w./-]*\.dart:)[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+:\d{1,5}\b'),
    (_) => '<address>',
  );
  out = out.replaceAllMapped(
    RegExp(r"""(lookup:?\s*['"]?)[^'"\s,]+(['"]?)""", caseSensitive: false),
    (m) => '${m[1]}<address>${m[2]}',
  );
  // What Dart's SocketException adds: "address = host, port = 13378".
  out = out.replaceAllMapped(
    RegExp(r'(address = )[^\s,]+'),
    (m) => '${m[1]}<address>',
  );
  return out;
}
