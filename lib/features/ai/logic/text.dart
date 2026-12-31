import 'dart:convert';

/// The first JSON object in what a model wrote.
Map<String, dynamic>? jsonIn(String answer) {
  final start = answer.indexOf('{');
  final end = answer.lastIndexOf('}');
  if (start < 0 || end < start) return null;
  try {
    final json = jsonDecode(answer.substring(start, end + 1));
    return json is Map<String, dynamic> ? json : null;
  } on FormatException {
    return null;
  }
}

const _dot = '\u2024';
final _abbreviations = RegExp(
  r'\b(Mr|Mrs|Ms|Dr|St|Prof|Jr|Sr|Capt|Col|Gen|Lt|Sgt|Rev|vs|[A-Z])\.(?= )',
);

/// Chinese and Japanese put no space after a sentence.
final _sentence = RegExp(r'.+?(?:[。！？]+["”’)」』]*|[.!?…]+["”’)]*(?=\s|$))');

/// The first sentences, without the marks of a chat. A model that was cut off
/// ends in half a sentence, which goes. Null when nothing is left.
String? sentences(String answer, int most) {
  final text = answer
      .replaceAll(RegExp('<[^>]{1,40}>'), ' ')
      .replaceAll(RegExp('[*#`_]+'), '')
      .replaceAll(RegExp(r'\s+'), ' ')
      .trim()
      // The dot of "Mr." ends no sentence, so it is another sign for a moment.
      .replaceAllMapped(_abbreviations, (m) => '${m[1]}$_dot');
  final found = {
    for (final match in _sentence.allMatches(text))
      if (match[0]!.contains(RegExp(r'\p{L}', unicode: true)))
        match[0]!.trim().replaceAll(_dot, '.'),
  };
  return found.isEmpty ? null : found.take(most).join(' ');
}

/// As many genres as a small model can take in.
String genreList(List<String> genres) => cut(genres.join(', '), 1200, ', ');

/// The start of [text], ended at [at] when it is too long.
String cut(String text, int most, [String at = ' ']) {
  if (text.length <= most) return text;
  final end = text.lastIndexOf(at, most);
  return text.substring(0, end > 0 ? end : most);
}
