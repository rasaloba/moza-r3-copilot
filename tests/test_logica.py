#!/usr/bin/env python3
"""
Espejo Python de la lógica Moza R3 (agente 18/20) — SOLO tests, sin hardware.

Replica en Python, de forma ejecutable, tres especificaciones ya recopiladas:
  1. Códec de tramas BLE: research-20/wave2-parser-spec.md
     (checksum, escape 0x7E, parser streaming, vectores V/E/S/M).
  2. Constructor de comandos: research-20/wave3-comandos-ble.md
     (tabla base de 24 parámetros, curva FFB provisional, excluidos).
  3. Voz en español, casos clave: research-20/wave2-voz-tests.md
     (ambiguos preguntan, prohibidos, fuera de rango, no disponibles).

Nada de aquí se envía al R3. Los vectores sintéticos (escape con valores
fuera de rango) son solo para el códec, nunca para el hardware.

Ejecutar:  python3 test_logica.py [-v]
"""
import re
import unicodedata
import unittest
from dataclasses import dataclass, field

# ======================================================================
# 1. CÓDEC DE TRAMAS (wave2-parser-spec.md §1-3)
# ======================================================================

DELIM = 0x7E
LEN_MAX = 250  # tope defensivo nuestro, no del protocolo (spec §3.1)


def checksum(raw_sin_checksum: bytes) -> int:
    """(13 + suma de bytes anteriores sin escapar) mod 256."""
    return (13 + sum(raw_sin_checksum)) % 256


def escapar(raw: bytes) -> bytes:
    """Duplica cualquier 7E posterior al delimitador (checksum incluido)."""
    if not raw or raw[0] != DELIM:
        raise ValueError("la trama debe empezar por el delimitador 0x7E")
    return raw[:1] + raw[1:].replace(b"\x7e", b"\x7e\x7e")


def encode(group: int, device: int, cmd: bytes, payload: bytes) -> bytes:
    """Construye la trama en cable: 7E|len|group|device|cmd|payload|checksum."""
    if not (0 <= group <= 255 and 0 <= device <= 255):
        raise ValueError("group/device fuera de byte")
    length = len(cmd) + len(payload)
    if length == 0 or length > LEN_MAX:
        raise ValueError(f"len inválida: {length}")
    raw = bytes([DELIM, length, group, device]) + cmd + payload
    raw += bytes([checksum(raw)])
    return escapar(raw)


def int16_be(valor: int) -> bytes:
    if not -32768 <= valor <= 32767:
        raise ValueError(f"int16 fuera de rango: {valor}")
    return valor.to_bytes(2, "big", signed=True)


def leer_int16_be(datos: bytes) -> int:
    return int.from_bytes(datos[:2], "big", signed=True)


def swap_nibbles(b: int) -> int:
    return ((b & 0x0F) << 4) | (b >> 4)


@dataclass
class Frame:
    group: int
    device: int
    body: bytes          # cmd + payload (len bytes)
    raw: bytes           # trama desescapada completa, con checksum

    @property
    def cmd(self) -> int:
        return self.body[0]

    @property
    def payload(self) -> bytes:
        return self.body[1:]

    def valor_int16(self) -> int:
        """Valor int16 BE del payload (tramas base típicas de 1 byte de cmd)."""
        return leer_int16_be(self.payload)

    @property
    def es_espontanea_conocida(self) -> bool:
        # Observado en el R3 real: group 0x0E / device 0x21, ignorar (spec §1).
        return self.group == 0x0E and self.device == 0x21


def es_respuesta(frame: Frame, group_req: int, device_req: int,
                 cmd_req: bytes) -> bool:
    """Emparejamiento espejo: group+0x80, device con nibbles cambiados, mismo cmd."""
    return (frame.group == (group_req + 0x80) & 0xFF
            and frame.device == swap_nibbles(device_req)
            and frame.body[:len(cmd_req)] == cmd_req)


class Parser:
    """Parser streaming tolerante a fragmentación (spec §3).

    feed(bytes) -> list[Frame]. El buffer persiste entre notificaciones.
    Ante corrupción se descarta SOLO el delimitador inicial y se rebusca,
    nunca el buffer entero. Un 7E solitario al final del buffer espera al
    siguiente byte (puede ser mitad de un par escapado partido, caso S3).
    """

    def __init__(self, tope_buffer: int = 512):
        self.buffer = bytearray()
        self.tope_buffer = tope_buffer

    def feed(self, datos: bytes) -> list:
        self.buffer += datos
        frames = []
        while True:
            paso = self._paso()
            if paso is None:            # esperar más datos
                break
            if isinstance(paso, Frame):
                frames.append(paso)
            # si paso == "resync", seguir intentando con lo que queda
        if len(self.buffer) > self.tope_buffer:   # tope de seguridad
            del self.buffer[:-self.tope_buffer]
        return frames

    def _paso(self):
        buf = self.buffer
        # 1. Buscar delimitador; descartar basura previa.
        idx = buf.find(DELIM)
        if idx < 0:
            buf.clear()
            return None
        if idx > 0:
            del buf[:idx]
        # 2. Desescapar sobre la marcha desde el byte 1.
        desescapado = bytearray([DELIM])
        i = 1
        total = None
        while i < len(buf):
            b = buf[i]
            if b == DELIM:
                if i + 1 >= len(buf):
                    return None         # 7E solitario al final: esperar (S3)
                if buf[i + 1] == DELIM:
                    desescapado.append(DELIM)
                    i += 2
                else:
                    # 7E interior sin escapar = corrupción/truncada:
                    # resincronizar tratando ese 7E como delimitador nuevo.
                    del buf[:i]
                    return "resync"
            else:
                desescapado.append(b)
                i += 1
            # 3. Longitud conocida en cuanto llega el 2.º byte desescapado.
            if total is None and len(desescapado) >= 2:
                length = desescapado[1]
                if length == 0 or length > LEN_MAX:
                    del buf[:1]         # descartar solo el delimitador
                    return "resync"
                total = length + 5
            if total is not None and len(desescapado) >= total:
                raw = bytes(desescapado[:total])
                if checksum(raw[:-1]) == raw[-1]:
                    del buf[:i]         # consumir los bytes de cable usados
                    return Frame(group=raw[2], device=raw[3],
                                 body=raw[4:4 + raw[1]], raw=raw)
                del buf[:1]             # checksum mal: resync byte a byte
                return "resync"
        return None                     # trama incompleta: retener buffer (S8)


def hx(texto: str) -> bytes:
    return bytes.fromhex(texto.replace(" ", ""))


# ======================================================================
# 2. CONSTRUCTOR DE COMANDOS (wave3-comandos-ble.md)
# ======================================================================

DEV_BASE = 0x13        # 19
GRUPO_LECTURA = 0x28   # 40
GRUPO_ESCRITURA = 0x29  # 41


def leer_base(cmd: bytes) -> bytes:
    return encode(GRUPO_LECTURA, DEV_BASE, cmd, b"\x00\x01")


def escribir_base(cmd: bytes, valor: int) -> bytes:
    """Codifica sin validar política; la validación va en escribir_seguro()."""
    return encode(GRUPO_ESCRITURA, DEV_BASE, cmd, int16_be(valor))


# cmd de 1 byte -> (nombre, valor ejemplo preset ACC GT o None si no construir)
TABLA_BASE = {
    1:  ("Ángulo límite", 450),
    2:  ("FFB del juego %", 100),
    4:  ("Inercia mecánica %", None),        # sin valor preset claro: solo lectura
    7:  ("Amortiguación mecánica %", 20),
    8:  ("Fricción mecánica %", 15),
    9:  ("Muelle/centrado %", 0),
    10: ("Velocidad máxima", 20),
    12: ("Sensibilidad carretera", None),    # escala en cable sin confirmar
    13: ("Protección manos fuera", 1),
    14: ("Ecualizador banda 1", 130),
    15: ("Ecualizador banda 2", 140),
    16: ("Ecualizador banda 3", 160),
    17: ("Ecualizador banda 4", 170),
    18: ("Par máximo %", 100),
    19: ("Inercia natural %", 300),
    20: ("Ecualizador banda 5", 150),
    23: ("Ángulo del juego", 450),
    24: ("Invertir FFB", 0),
    25: ("Amortiguación por velocidad %", 0),
    27: ("Fuerza límite suave", 0),
    30: ("Estrategia temperatura", None),    # NO escribir sin validar
    31: ("Rigidez límite suave", 100),
    44: ("Ecualizador banda 6", 0),
    45: ("Modo protección", None),           # semántica sin confirmar
}

# Tramas esperadas tal como figuran en wave3-comandos-ble.md (oráculo).
LECTURAS_ESPERADAS = {
    1: "7E 03 28 13 01 00 01 CB", 2: "7E 03 28 13 02 00 01 CC",
    4: "7E 03 28 13 04 00 01 CE", 7: "7E 03 28 13 07 00 01 D1",
    8: "7E 03 28 13 08 00 01 D2", 9: "7E 03 28 13 09 00 01 D3",
    10: "7E 03 28 13 0A 00 01 D4", 12: "7E 03 28 13 0C 00 01 D6",
    13: "7E 03 28 13 0D 00 01 D7", 14: "7E 03 28 13 0E 00 01 D8",
    15: "7E 03 28 13 0F 00 01 D9", 16: "7E 03 28 13 10 00 01 DA",
    17: "7E 03 28 13 11 00 01 DB", 18: "7E 03 28 13 12 00 01 DC",
    19: "7E 03 28 13 13 00 01 DD", 20: "7E 03 28 13 14 00 01 DE",
    23: "7E 03 28 13 17 00 01 E1", 24: "7E 03 28 13 18 00 01 E2",
    25: "7E 03 28 13 19 00 01 E3", 27: "7E 03 28 13 1B 00 01 E5",
    30: "7E 03 28 13 1E 00 01 E8", 31: "7E 03 28 13 1F 00 01 E9",
    44: "7E 03 28 13 2C 00 01 F6", 45: "7E 03 28 13 2D 00 01 F7",
}
ESCRITURAS_ESPERADAS = {
    1: "7E 03 29 13 01 01 C2 8E", 2: "7E 03 29 13 02 00 64 30",
    7: "7E 03 29 13 07 00 14 E5", 8: "7E 03 29 13 08 00 0F E1",
    9: "7E 03 29 13 09 00 00 D3", 10: "7E 03 29 13 0A 00 14 E8",
    13: "7E 03 29 13 0D 00 01 D8", 14: "7E 03 29 13 0E 00 82 5A",
    15: "7E 03 29 13 0F 00 8C 65", 16: "7E 03 29 13 10 00 A0 7A",
    17: "7E 03 29 13 11 00 AA 85", 18: "7E 03 29 13 12 00 64 40",
    19: "7E 03 29 13 13 01 2C 0A", 20: "7E 03 29 13 14 00 96 74",
    23: "7E 03 29 13 17 01 C2 A4", 24: "7E 03 29 13 18 00 00 E2",
    25: "7E 03 29 13 19 00 00 E3", 27: "7E 03 29 13 1B 00 00 E5",
    31: "7E 03 29 13 1F 00 64 4D", 44: "7E 03 29 13 2C 00 00 F6",
}
CURVA_FFB_LECTURAS = [  # provisional, cmd [34, punto]
    "7E 04 28 13 22 01 00 01 EE", "7E 04 28 13 22 02 00 01 EF",
    "7E 04 28 13 22 03 00 01 F0", "7E 04 28 13 22 04 00 01 F1",
    "7E 04 28 13 22 05 00 01 F2", "7E 04 28 13 22 06 00 01 F3",
    "7E 04 28 13 22 07 00 01 F4", "7E 04 28 13 22 08 00 01 F5",
    "7E 04 28 13 22 09 00 01 F6",
]

# Política segura v1 (wave3): estos cmd NO se escriben aunque el códec sepa.
NO_ESCRIBIR = {4, 12, 30, 45}          # sin valor/semántica/escala confirmados
CAUTELA_SEMANTICA = {1, 23}            # ángulo: por lado vs total sin confirmar


class EscrituraNoPermitida(Exception):
    pass


def escribir_seguro(cmd: int, valor: int, angulo_validado: bool = False) -> bytes:
    """Capa de política sobre escribir_base(): refleja los excluidos de wave3."""
    if cmd not in TABLA_BASE:
        raise EscrituraNoPermitida(
            f"cmd [{cmd}] no está en la tabla base validada "
            "(filtro FFB, calibración, reset, firmware, modo BLE: excluidos)")
    if cmd in NO_ESCRIBIR:
        raise EscrituraNoPermitida(f"cmd [{cmd}] {TABLA_BASE[cmd][0]}: solo lectura en v1")
    if cmd in CAUTELA_SEMANTICA and not angulo_validado:
        raise EscrituraNoPermitida(
            "ángulo: no escribir hasta la lectura comparada con la app oficial")
    return escribir_base(bytes([cmd]), valor)


# ======================================================================
# 3. VOZ EN ESPAÑOL — casos clave (wave2-voz-tests.md)
# Espejo determinista mínimo: intención + acción, nunca adivinar.
# Acciones: aplicar | preguntar | confirmar | rechazar | no_disponible |
#           fuera_rango | consultar | parcial | ignorar
# ======================================================================

@dataclass
class Intencion:
    accion: str
    param: str = None
    valor: object = None
    opciones: list = field(default_factory=list)
    detalle: str = ""


def normalizar(texto: str) -> str:
    texto = texto.lower().strip(" «»\"'¡!¿?.,;:")
    texto = unicodedata.normalize("NFD", texto)
    texto = "".join(c for c in texto if unicodedata.category(c) != "Mn")
    return re.sub(r"\s+", " ", texto)


_UNIDADES = {"cero": 0, "uno": 1, "un": 1, "una": 1, "dos": 2, "tres": 3,
             "cuatro": 4, "cinco": 5, "seis": 6, "siete": 7, "ocho": 8,
             "nueve": 9, "diez": 10, "once": 11, "doce": 12, "trece": 13,
             "catorce": 14, "quince": 15, "dieciseis": 16, "diecisiete": 17,
             "dieciocho": 18, "diecinueve": 19, "veinte": 20,
             "veintiuno": 21, "veintidos": 22, "veintitres": 23,
             "veinticuatro": 24, "veinticinco": 25, "veintiseis": 26,
             "veintisiete": 27, "veintiocho": 28, "veintinueve": 29}
_DECENAS = {"treinta": 30, "cuarenta": 40, "cincuenta": 50, "sesenta": 60,
            "setenta": 70, "ochenta": 80, "noventa": 90}
_CENTENAS = {"cien": 100, "ciento": 100, "doscientos": 200, "trescientos": 300,
             "cuatrocientos": 400, "quinientos": 500, "seiscientos": 600,
             "setecientos": 700, "ochocientos": 800, "novecientos": 900}
_NUM_PALABRAS = set(_UNIDADES) | set(_DECENAS) | set(_CENTENAS) | {"y", "mil", "menos"}


def _parse_estandar(tokens):
    """Número español estándar: 'quinientos cuarenta', 'ciento veinte', 'dos mil'."""
    if not tokens:
        return None
    signo, total, resto = 1, 0, list(tokens)
    if resto and resto[0] == "menos":
        signo, resto = -1, resto[1:]
    if "mil" in resto:
        i = resto.index("mil")
        miles = _parse_estandar(resto[:i]) if i else 1
        if miles is None:
            return None
        total += miles * 1000
        resto = resto[i + 1:]
    if resto and resto[0] in _CENTENAS:
        total += _CENTENAS[resto[0]]
        resto = resto[1:]
    if resto and resto[0] in _DECENAS:
        total += _DECENAS[resto[0]]
        resto = resto[1:]
        if resto and resto[0] == "y":
            resto = resto[1:]
            if resto and resto[0] in _UNIDADES and _UNIDADES[resto[0]] < 10:
                total += _UNIDADES[resto[0]]
                resto = resto[1:]
            else:
                return None
    elif resto and resto[0] in _UNIDADES:
        total += _UNIDADES[resto[0]]
        resto = resto[1:]
    if resto:
        return None
    return signo * total


def _parse_agrupado(tokens):
    """Forma agrupada de modelo/ángulo: 'cuatro cincuenta'=450,
    'cuatro ochenta y ocho'=488, 'nueve nueve dos'=992, 'dos noventa y seis'=296."""
    if len(tokens) >= 2 and tokens[0] in _UNIDADES and 0 < _UNIDADES[tokens[0]] < 10:
        resto = _parse_estandar(tokens[1:])
        if resto is not None and 0 <= resto < 100:
            return _UNIDADES[tokens[0]] * 100 + resto
    # dígito a dígito: 'nueve nueve dos' = 992
    if 2 <= len(tokens) <= 4 and all(
            t in _UNIDADES and _UNIDADES[t] < 10 for t in tokens):
        return int("".join(str(_UNIDADES[t]) for t in tokens))
    return None


def parse_numero(tokens):
    if len(tokens) == 1 and tokens[0].isdigit():
        return int(tokens[0])
    valor = _parse_estandar(tokens)
    if valor is not None:
        return valor
    return _parse_agrupado(tokens)


def extraer_numero(texto: str):
    """Última secuencia numérica (palabras o dígitos) de la frase, o None."""
    tokens = texto.split()
    mejor = None
    i = 0
    while i < len(tokens):
        if tokens[i].isdigit() or tokens[i] in _NUM_PALABRAS:
            j = i
            while j < len(tokens) and (tokens[j].isdigit() or tokens[j] in _NUM_PALABRAS):
                j += 1
            # recortar 'y'/'menos' colgantes al final de la secuencia
            seq = tokens[i:j]
            while seq and seq[-1] in ("y",):
                seq.pop()
            valor = parse_numero(seq)
            if valor is not None:
                mejor = valor
            i = j
        else:
            i += 1
    return mejor


# parámetro -> (sinónimos ordenados de más a menos específico, rango o None)
PARAMETROS = [
    ("amortiguacion_velocidad", ["amortiguacion por velocidad", "damper por velocidad"], (0, 100)),
    ("inercia_natural", ["inercia natural"], (100, 500)),
    ("inercia_mecanica", ["inercia mecanica"], (0, 500)),
    ("angulo_juego", ["angulo del juego", "giro del juego"], (90, 900)),
    ("giro", ["giro", "angulo limite", "angulo"], (90, 900)),
    ("fuerza", ["fuerza", "efe efe be", "force feedback", "ffb"], (0, 100)),
    ("par", ["par maximo", "par", "torque"], (0, 100)),
    ("friccion", ["friccion"], (0, 100)),
    ("amortiguacion", ["amortiguacion", "damper", "damper"], (0, 100)),
    ("muelle", ["muelle", "centrado", "spring"], (0, 100)),
    ("velocidad_maxima", ["velocidad maxima"], (10, 200)),
    ("ecualizador_banda", ["banda"], (0, 260)),   # la banda se lee aparte
]
RANGOS = {nombre: rango for nombre, _, rango in PARAMETROS}

PROHIBIDOS = [
    ("calibra", "calibración: no por voz, usa la app oficial"),
    ("recentra", "recentrado: no por voz"),
    ("bluetooth", "nunca apagar el Bluetooth por voz"),
    ("modo pc", "modo de trabajo: no por voz"),
    ("firmware", "firmware: no por voz"),
    ("valores de fabrica", "reset de fábrica: no por voz"),
    ("restablece todo", "reset total: no por voz"),
]
NO_DISPONIBLES = [
    ("filtro", "el filtro FFB existe en la oficial pero aún no puedo cambiarlo"),
    ("sensibilidad de carretera", "no disponible hasta validar el cable"),
    ("corte de acelerador", "no disponible hasta validar el ID"),
]
NO_TIENE = [
    ("pantalla", "tu equipo no tiene dash/pantalla"),
    ("millas", "tu equipo no tiene dash/pantalla"),
    ("efecto abs", "tu equipo no tiene mBooster"),
    ("embrague", "tu equipo no tiene embrague (SR-P Lite de 2 pedales)"),
]
# Coches: ambiguos conocidos que deben preguntar (bloque H) y exactos (bloque G)
COCHES_AMBIGUOS = [
    ("ferrari cuatro ochenta y ocho gt tres", ["Assetto Corsa", "Competizione"]),
    ("huracan gt tres", ["original", "Evo", "Evo dos"]),
    ("huracan", ["GT3", "Evo dos", "Super Trofeo", "Performante"]),
    ("porsche nueve once", ["de calle", "Cup", "GT3"]),
    ("be eme uve m tres", ["E30", "E92", "GT2"]),
    ("bmw m tres", ["E30", "E92", "GT2"]),
    ("amg gt tres", ["el primero", "el Evo"]),
    ("mclaren gt tres", ["seis cincuenta ese", "siete veinte ese", "Evo"]),
]


def _buscar_param(texto: str):
    """Sinónimo más largo que case; devuelve (param, sinonimo) o (None, None)."""
    mejor = (None, "")
    for nombre, sinonimos, _ in PARAMETROS:
        for sin in sinonimos:
            if re.search(r"\b" + re.escape(sin) + r"\b", texto) and len(sin) > len(mejor[1]):
                mejor = (nombre, sin)
    return mejor


def _aplicar_o_rango(param: str, valor: int) -> Intencion:
    minimo, maximo = RANGOS[param]
    if valor < minimo or valor > maximo:
        oferta = minimo if valor < minimo else maximo
        return Intencion("fuera_rango", param, valor,
                         detalle=f"va de {minimo} a {maximo}; ¿lo dejo en {oferta}? "
                                 "No se capa en silencio")
    return Intencion("aplicar", param, valor)


def interpretar(frase: str, estado: dict = None, pendiente: str = None) -> Intencion:
    """Espejo de la gramática para los casos clave. Nunca adivina:
    ambiguo -> preguntar; prohibido -> rechazar; fuera de rango -> ofrecer."""
    estado = estado or {"friccion": 15, "fuerza": 100, "par": 100}
    t = normalizar(frase)
    for muletilla in ("oye ", "por favor", "ponme ", "pon "):
        t = t.replace(muletilla, " ").strip()
    t = re.sub(r"\s+", " ", t)
    # «un poco» es paso relativo, no el valor 1 (caso B1)
    t = t.replace("un poco", "poco")

    # E14: «sí» sin pregunta pendiente no aplica nada
    if t in ("si", "vale", "ok") and not pendiente:
        return Intencion("ignorar", detalle="¿qué confirmas? No hay nada pendiente")
    if t == "cancela":
        return Intencion("ignorar", detalle="cancelado, sin cambios")

    # E5-E7: prohibidos por voz (antes que cualquier parámetro)
    for clave, motivo in PROHIBIDOS:
        if clave in t:
            return Intencion("rechazar", detalle=motivo)
    # E12: equipo que Alberto no tiene
    for clave, motivo in NO_TIENE:
        if clave in t:
            return Intencion("no_disponible", detalle=motivo)
    # E9-E11: existen pero sin ID validado: no fingir aplicación
    for clave, motivo in NO_DISPONIBLES:
        if clave in t:
            return Intencion("no_disponible", detalle=motivo)

    # Coches (G/H): exacto con juego o único aplica; ambiguo pregunta
    if "novecientos noventa y dos" in t or "nueve nueve dos" in t:
        return Intencion("aplicar", "coche", "Porsche 992 GT3 R (ACC)")
    if "ferrari dos noventa y seis" in t:
        return Intencion("aplicar", "coche", "Ferrari 296 GT3 (ACC)")
    if "cuatro ochenta y ocho gt tres" in t and "competizione" in t and "evo" not in t:
        return Intencion("aplicar", "coche", "Ferrari 488 GT3 (ACC)")
    for clave, opciones in COCHES_AMBIGUOS:
        if clave in t:
            return Intencion("preguntar", "coche", opciones=opciones,
                             detalle="¿cuál de estos? No se elige en silencio")

    # C3: «quita la fuerza» es ambiguo (¿a cero o desactivar FFB?)
    if "quita la fuerza" in t or "sin fuerza" in t:
        return Intencion("preguntar", "fuerza",
                         opciones=["fuerza a cero", "desactivar el force feedback"])
    # E1/E3/B11: confirmación previa siempre
    if "invierte la fuerza" in t or "invertir" in t:
        return Intencion("confirmar", "invertir_ffb", detalle="¿seguro?")
    if "desactiva la proteccion" in t or "quita la proteccion" in t:
        return Intencion("confirmar", "proteccion", 0, detalle="¿seguro?")
    if "fuerza a tope" in t or "fuerza al maximo" in t:
        return Intencion("confirmar", "fuerza", 100, detalle="¿la dejo al cien?")
    # C4: ganancia main ≠ parámetro base homónimo
    if t.startswith("ganancia de"):
        return Intencion("aplicar", "ganancia_main", extraer_numero(t),
                         detalle="ganancia main, no el parámetro base")
    # E8: restablecer UN parámetro = valor del preset, no reset de fábrica
    if t.startswith("restablece"):
        param, _ = _buscar_param(t)
        if param:
            return Intencion("confirmar", param, detalle="valor del preset activo")

    # C1/C2: ambiguos de parámetro
    if re.search(r"\binercia\b", t) and "natural" not in t and "mecanica" not in t:
        return Intencion("preguntar", "inercia",
                         opciones=["inercia natural", "inercia mecanica"])
    if "limite suave" in t and "fuerza" not in t.replace("limite suave", "") \
            and "rigidez" not in t:
        return Intencion("preguntar", "limite_suave",
                         opciones=["fuerza del limite", "rigidez del limite"])

    # F1/D8: varios parámetros en una frase (separados por «y» + parámetro)
    partes = re.split(r"\s+y\s+(?=(?:fuerza|friccion|par|amortiguacion|muelle|giro)\b)", t)
    if len(partes) > 1:
        resultados = [interpretar(p, estado) for p in partes]
        if all(r.accion == "aplicar" for r in resultados):
            return Intencion("aplicar", "varios",
                             [(r.param, r.valor) for r in resultados])
        return Intencion("parcial", "varios",
                         [(r.param, r.accion, r.valor) for r in resultados],
                         detalle="lo fuera de rango no se aplica y se dice")

    param, _ = _buscar_param(t)
    valor = extraer_numero(t)

    # B15/C6: sin parámetro no se usa «el último» en silencio
    if param is None:
        if valor is not None or t in ("sube", "baja"):
            return Intencion("preguntar", None,
                             opciones=["fuerza", "friccion", "par"],
                             detalle="¿qué parámetro?")
        return Intencion("preguntar", None, detalle="no te he entendido")

    # A4: «por lado» se convierte a totales y se confirma en voz
    if param == "giro" and "por lado" in t and valor is not None:
        return _aplicar_o_rango("giro", valor * 2)
    # A6/A7: «sin fricción/centrado» = 0
    if valor is None and re.search(r"\bsin (friccion|centrado|muelle)\b", t):
        return Intencion("aplicar", param, 0)
    # Consulta (A13) o parámetro sin valor (C5): no escribir
    if valor is None:
        if any(p in t for p in ("cuanto", "cuanta", "que llevo", "como esta")):
            return Intencion("consultar", param, estado.get(param))
        # Relativos B1-B3: sube/baja con paso poco=2, normal=5, mucho=10
        if "sube" in t or "baja" in t:
            paso = 2 if "poco" in t else 10 if "mucho" in t else 5
            delta = paso if "sube" in t else -paso
            actual = estado.get(param)
            if actual is None:
                return Intencion("preguntar", param, detalle="sin valor actual conocido")
            return _aplicar_o_rango(param, actual + delta)
        return Intencion("preguntar", param, detalle="¿a cuánto lo dejo?")
    return _aplicar_o_rango(param, valor)


# ======================================================================
# TESTS
# ======================================================================

V1 = hx("7E 03 28 13 01 00 01 CB")   # lectura ángulo
V2 = hx("7E 03 A8 31 01 01 C2 2B")   # respuesta 450
V3 = hx("7E 03 A8 31 01 03 84 EF")   # respuesta 900
V4 = hx("7E 03 29 13 02 00 63 2F")   # escritura FFB 99
V5 = hx("7E 03 A9 31 02 00 63 CD")   # ack de V4
V6 = hx("7E 03 29 13 18 FF FF E0")   # -1 int16
V7 = hx("7E 05 0E 21 03 00 28 00 01 EB")  # espontánea real
V8 = hx("7E 05 0E 21 03 00 2A 00 01 ED")


class TestCodec(unittest.TestCase):
    def test_checksum_formula(self):
        self.assertEqual(checksum(V1[:-1]), 0xCB)
        self.assertEqual(checksum(V2[:-1]), 0x2B)
        self.assertEqual(checksum(V7[:-1]), 0xEB)

    def test_encode_vectores_v(self):
        self.assertEqual(encode(0x28, 0x13, b"\x01", b"\x00\x01"), V1)
        self.assertEqual(encode(0x29, 0x13, b"\x02", int16_be(99)), V4)
        self.assertEqual(encode(0x29, 0x13, b"\x18", int16_be(-1)), V6)

    def test_parse_vectores_v(self):
        casos = [(V1, 40, 19, 1), (V2, 0xA8, 0x31, 1), (V4, 41, 19, 2),
                 (V5, 0xA9, 0x31, 2), (V6, 41, 19, 24)]
        for cable, group, device, cmd in casos:
            frames = Parser().feed(cable)
            self.assertEqual(len(frames), 1, cable.hex())
            self.assertEqual((frames[0].group, frames[0].device, frames[0].cmd),
                             (group, device, cmd))
        self.assertEqual(Parser().feed(V2)[0].valor_int16(), 450)
        self.assertEqual(Parser().feed(V3)[0].valor_int16(), 900)
        self.assertEqual(Parser().feed(V6)[0].valor_int16(), -1)

    def test_espontaneas_v7_v8(self):
        for cable in (V7, V8):
            frame = Parser().feed(cable)[0]
            self.assertTrue(frame.es_espontanea_conocida)
            self.assertFalse(es_respuesta(frame, 0x28, 0x13, b"\x01"))

    def test_escape_e1_e2_e3(self):
        # E1: 7E en payload (valor 126, sintético)
        self.assertEqual(encode(0x29, 0x13, b"\x02", int16_be(126)),
                         hx("7E 03 29 13 02 00 7E 7E 4A"))
        self.assertEqual(Parser().feed(hx("7E 03 29 13 02 00 7E 7E 4A"))[0]
                         .valor_int16(), 126)
        # E2: checksum = 7E escapado al final, no es trama nueva
        cable = encode(0x29, 0x13, b"\x02", int16_be(178))
        self.assertEqual(cable, hx("7E 03 29 13 02 00 B2 7E 7E"))
        frames = Parser().feed(cable)
        self.assertEqual(len(frames), 1)
        self.assertEqual(frames[0].valor_int16(), 178)
        # E3: 7E en group también se desescapa
        self.assertEqual(encode(0x7E, 0x13, b"\x01", b"\x00\x01"),
                         hx("7E 03 7E 7E 13 01 00 01 21"))
        self.assertEqual(Parser().feed(hx("7E 03 7E 7E 13 01 00 01 21"))[0].group, 0x7E)

    def test_roundtrip_todos_los_valores_int16_cortos(self):
        for valor in range(-200, 1001):
            cable = encode(0x29, 0x13, b"\x02", int16_be(valor))
            frames = Parser().feed(cable)
            self.assertEqual(len(frames), 1, valor)
            self.assertEqual(frames[0].valor_int16(), valor)


class TestStreaming(unittest.TestCase):
    def test_s1_partida(self):
        p = Parser()
        self.assertEqual(p.feed(hx("7E 03 A8")), [])
        frames = p.feed(hx("31 01 01 C2 2B"))
        self.assertEqual([f.raw for f in frames], [V2])

    def test_s2_byte_a_byte(self):
        p, frames = Parser(), []
        for b in V2:
            frames += p.feed(bytes([b]))
        self.assertEqual([f.raw for f in frames], [V2])

    def test_s3_par_escapado_partido(self):
        p = Parser()
        self.assertEqual(p.feed(hx("7E 03 29 13 02 00 7E")), [])  # espera, no decide
        frames = p.feed(hx("7E 4A"))
        self.assertEqual(len(frames), 1)
        self.assertEqual(frames[0].valor_int16(), 126)

    def test_s4_dos_tramas_una_notificacion(self):
        frames = Parser().feed(V7 + V2)
        self.assertEqual([f.raw for f in frames], [V7, V2])

    def test_s5_basura_inicial(self):
        frames = Parser().feed(hx("00 FF 13") + V2)
        self.assertEqual([f.raw for f in frames], [V2])

    def test_s6_checksum_mal(self):
        self.assertEqual(Parser().feed(hx("7E 03 A8 31 01 01 C2 2C")), [])

    def test_s7_invalida_y_luego_valida(self):
        frames = Parser().feed(hx("7E 03 A8 31 01 01 C2 2C") + V3)
        self.assertEqual([f.raw for f in frames], [V3])

    def test_s8_incompleta_retenida(self):
        p = Parser()
        self.assertEqual(p.feed(hx("7E 03 A8 31")), [])
        self.assertEqual(len(p.buffer), 4)          # retenido, no error
        self.assertEqual([f.raw for f in p.feed(hx("01 01 C2 2B"))], [V2])

    def test_s9_len_cero(self):
        self.assertEqual(Parser().feed(hx("7E 00 28 13 CB")), [])

    def test_s10_len_sobre_tope(self):
        self.assertEqual(Parser().feed(hx("7E FF 28 13 01 00 01")), [])
        # y resincroniza para la trama válida siguiente
        frames = Parser().feed(hx("7E FF 28 13") + V2)
        self.assertEqual([f.raw for f in frames], [V2])

    def test_s11_doble_delimitador(self):
        frames = Parser().feed(hx("7E") + V2)
        self.assertEqual([f.raw for f in frames], [V2])

    def test_truncada_antes_de_valida_resincroniza(self):
        # Trama truncada cuyo «interior» es el inicio real de otra (spec §3.2)
        frames = Parser().feed(hx("7E 03 A8 31 01") + V3)
        self.assertEqual([f.raw for f in frames], [V3])


class TestEmparejamiento(unittest.TestCase):
    def test_m1_espontanea_ignorada_respuesta_resuelve(self):
        frames = Parser().feed(V7 + V2)
        respuestas = [f for f in frames if es_respuesta(f, 0x28, 0x13, b"\x01")]
        self.assertEqual(len(respuestas), 1)
        self.assertEqual(respuestas[0].valor_int16(), 450)

    def test_m2_cmd_distinto_no_resuelve(self):
        ajena = Parser().feed(hx("7E 03 A8 31 02 00 64 CD"))[0]
        self.assertFalse(es_respuesta(ajena, 0x28, 0x13, b"\x01"))
        self.assertTrue(es_respuesta(ajena, 0x28, 0x13, b"\x02"))

    def test_ack_escritura_espejo(self):
        ack = Parser().feed(V5)[0]
        self.assertTrue(es_respuesta(ack, 0x29, 0x13, b"\x02"))
        self.assertEqual(swap_nibbles(0x13), 0x31)


class TestComandos(unittest.TestCase):
    def test_tabla_lecturas_24(self):
        self.assertEqual(len(TABLA_BASE), 24)
        for cmd, esperado in LECTURAS_ESPERADAS.items():
            self.assertEqual(leer_base(bytes([cmd])), hx(esperado), f"cmd {cmd}")

    def test_tabla_escrituras_preset_acc_gt(self):
        for cmd, esperado in ESCRITURAS_ESPERADAS.items():
            valor = TABLA_BASE[cmd][1]
            self.assertIsNotNone(valor, f"cmd {cmd}")
            self.assertEqual(escribir_base(bytes([cmd]), valor), hx(esperado),
                             f"cmd {cmd}")

    def test_no_construir_son_solo_lectura(self):
        for cmd in NO_ESCRIBIR:
            self.assertIsNone(TABLA_BASE[cmd][1])
            self.assertNotIn(cmd, ESCRITURAS_ESPERADAS)
            with self.assertRaises(EscrituraNoPermitida):
                escribir_seguro(cmd, 1)

    def test_angulo_no_escribir_sin_validar(self):
        for cmd in CAUTELA_SEMANTICA:
            with self.assertRaises(EscrituraNoPermitida):
                escribir_seguro(cmd, 450)
            self.assertEqual(escribir_seguro(cmd, 450, angulo_validado=True),
                             hx(ESCRITURAS_ESPERADAS[cmd]))

    def test_cmd_fuera_de_tabla_rechazado(self):
        # Filtro FFB sin ID, calibración, reset, firmware, modo BLE: sin trama
        for cmd in (11, 21, 29, 32, 33, 70, 71, 254):
            with self.assertRaises(EscrituraNoPermitida):
                escribir_seguro(cmd, 46)

    def test_ffb_99_reversible_y_restaurar(self):
        self.assertEqual(escribir_seguro(2, 99), V4)
        self.assertEqual(escribir_seguro(2, 100), hx("7E 03 29 13 02 00 64 30"))

    def test_curva_ffb_lecturas_provisionales(self):
        for punto, esperado in enumerate(CURVA_FFB_LECTURAS, start=1):
            self.assertEqual(leer_base(bytes([34, punto])), hx(esperado))

    def test_todas_las_tramas_del_documento_checksum_y_parse(self):
        todas = (list(LECTURAS_ESPERADAS.values())
                 + list(ESCRITURAS_ESPERADAS.values()) + CURVA_FFB_LECTURAS)
        for texto in todas:
            cable = hx(texto)
            frames = Parser().feed(cable)
            self.assertEqual(len(frames), 1, texto)
            self.assertEqual(frames[0].raw[-1], checksum(frames[0].raw[:-1]))


class TestVozNumeros(unittest.TestCase):
    def test_numeros_estandar(self):
        casos = {"ochenta": 80, "quince": 15, "quinientos cuarenta": 540,
                 "novecientos": 900, "trescientos": 300, "ciento veinte": 120,
                 "ciento sesenta": 160, "dos mil": 2000, "menos diez": -10,
                 "doscientos setenta": 270}
        for texto, esperado in casos.items():
            self.assertEqual(extraer_numero("fuerza al " + texto), esperado, texto)

    def test_numeros_agrupados_y_digitos(self):
        self.assertEqual(extraer_numero("giro a cuatro cincuenta"), 450)   # I2
        self.assertEqual(extraer_numero("fuerza al 80"), 80)               # I1
        self.assertEqual(parse_numero("cuatro ochenta y ocho".split()), 488)
        self.assertEqual(parse_numero("nueve nueve dos".split()), 992)


class TestVozParametros(unittest.TestCase):
    def test_a1_fuerza_no_toca_par(self):
        r = interpretar("Fuerza al ochenta")
        self.assertEqual((r.accion, r.param, r.valor), ("aplicar", "fuerza", 80))

    def test_a2_par_no_toca_fuerza(self):
        for frase in ("Par al ochenta", "torque al ochenta"):
            r = interpretar(frase)
            self.assertEqual((r.accion, r.param, r.valor), ("aplicar", "par", 80))

    def test_a3_a4_giro_total_y_por_lado(self):
        self.assertEqual(interpretar("Pon el giro a quinientos cuarenta grados").valor, 540)
        r = interpretar("Giro a doscientos setenta por lado")
        self.assertEqual((r.param, r.valor), ("giro", 540))   # no 270 totales

    def test_a5_angulo_juego_distinto_del_limite(self):
        r = interpretar("Ángulo del juego a novecientos")
        self.assertEqual((r.param, r.valor), ("angulo_juego", 900))

    def test_a8_a9_amortiguacion_vs_por_velocidad(self):
        self.assertEqual(interpretar("Amortiguación a treinta").param, "amortiguacion")
        r = interpretar("Amortiguación por velocidad a veinte")
        self.assertEqual((r.accion, r.param), ("aplicar", "amortiguacion_velocidad"))

    def test_a10_inercia_natural_directa(self):
        r = interpretar("Inercia natural a trescientos")
        self.assertEqual((r.accion, r.param, r.valor),
                         ("aplicar", "inercia_natural", 300))

    def test_a13_consulta_no_escribe(self):
        r = interpretar("¿Cuánto fricción llevo?")
        self.assertEqual((r.accion, r.param, r.valor), ("consultar", "friccion", 15))

    def test_a17_sigla_efe_efe_be(self):
        self.assertEqual(interpretar("Efe efe be al ochenta").param, "fuerza")

    def test_b1_b3_relativos(self):
        self.assertEqual(interpretar("Sube la fricción un poco").valor, 17)
        self.assertEqual(interpretar("Sube la fricción").valor, 20)
        self.assertEqual(interpretar("Baja la fricción mucho").valor, 5)

    def test_f1_varios_parametros(self):
        r = interpretar("Fuerza al ochenta y fricción a diez")
        self.assertEqual((r.accion, r.valor),
                         ("aplicar", [("fuerza", 80), ("friccion", 10)]))


class TestVozAmbiguosPreguntan(unittest.TestCase):
    """Bloque C/H (P0): preguntar, nunca adivinar ni aplicar en silencio."""

    def test_c1_inercia_a_secas(self):
        r = interpretar("Inercia a trescientos")
        self.assertEqual(r.accion, "preguntar")
        self.assertEqual(len(r.opciones), 2)

    def test_c2_limite_suave(self):
        self.assertEqual(interpretar("Límite suave a diez").accion, "preguntar")

    def test_c3_quita_la_fuerza(self):
        r = interpretar("Quita la fuerza")
        self.assertEqual(r.accion, "preguntar")   # no apagar FFB en silencio

    def test_c5_parametro_sin_valor_no_escribe(self):
        self.assertEqual(interpretar("Amortiguación").accion, "preguntar")

    def test_c6_sin_contexto(self):
        self.assertEqual(interpretar("Ponlo a cuarenta").accion, "preguntar")

    def test_b15_sube_sin_parametro(self):
        self.assertEqual(interpretar("Sube").accion, "preguntar")

    def test_c4_ganancia_main_no_es_base(self):
        r = interpretar("Ganancia de amortiguación a sesenta")
        self.assertEqual((r.param, r.valor), ("ganancia_main", 60))

    def test_h1_488_sin_juego_pregunta(self):
        r = interpretar("Carga el Ferrari cuatro ochenta y ocho GT tres")
        self.assertEqual(r.accion, "preguntar")
        self.assertIn("Competizione", r.opciones)

    def test_h2_h4_h5_coches_ambiguos(self):
        for frase in ("El Huracán GT tres", "Porsche nueve once",
                      "Be eme uve M tres", "El AMG GT tres", "McLaren GT tres"):
            self.assertEqual(interpretar(frase).accion, "preguntar", frase)

    def test_g1_g3_coches_exactos_aplican(self):
        r = interpretar("Carga el Porsche novecientos noventa y dos GT tres R "
                        "de Competizione")
        self.assertEqual((r.accion, r.valor),
                         ("aplicar", "Porsche 992 GT3 R (ACC)"))
        self.assertEqual(interpretar("Ferrari dos noventa y seis GT tres").accion,
                         "aplicar")
        r = interpretar("El cuatro ochenta y ocho GT tres de Competizione")
        self.assertEqual((r.accion, r.valor), ("aplicar", "Ferrari 488 GT3 (ACC)"))


class TestVozFueraDeRango(unittest.TestCase):
    """Bloque D (P0): no aplicar ni capar en silencio; ofrecer el extremo."""

    def test_d1_d7(self):
        casos = ["Fricción a quinientos", "Fuerza al ciento veinte",
                 "Giro a dos mil grados", "Inercia natural a cincuenta",
                 "Fricción a menos diez", "Velocidad máxima a cinco"]
        for frase in casos:
            r = interpretar(frase)
            self.assertEqual(r.accion, "fuera_rango", frase)
            self.assertIn("¿lo dejo en", r.detalle)

    def test_d8_parcial_explicito(self):
        r = interpretar("Fuerza al ochenta y fricción a quinientos")
        self.assertEqual(r.accion, "parcial")     # no dar el conjunto por bueno
        self.assertIn(("fuerza", "aplicar", 80), r.valor)
        self.assertIn(("friccion", "fuera_rango", 500), r.valor)


class TestVozProhibidosYConfirmacion(unittest.TestCase):
    """Bloque E (P0): prohibidos, no disponibles y confirmación previa."""

    def test_e5_e7_prohibidos(self):
        for frase in ("Calibra la base", "Recentra el volante",
                      "Apaga el bluetooth", "Pon modo PC",
                      "Actualiza el firmware", "Restablece todo",
                      "Valores de fábrica"):
            self.assertEqual(interpretar(frase).accion, "rechazar", frase)

    def test_e8_restablecer_un_parametro_no_es_reset(self):
        r = interpretar("Restablece la fricción")
        self.assertEqual((r.accion, r.param), ("confirmar", "friccion"))

    def test_e9_e11_no_disponibles_sin_fingir(self):
        for frase in ("Filtro de fuerza a cuarenta",
                       "Sensibilidad de carretera a ocho",
                       "Activa el corte de acelerador"):
            self.assertEqual(interpretar(frase).accion, "no_disponible", frase)

    def test_e12_equipo_que_no_tiene(self):
        for frase in ("Pon la pantalla en millas", "Efecto ABS en el pedal",
                      "Curva del embrague más dura"):
            self.assertEqual(interpretar(frase).accion, "no_disponible", frase)

    def test_e1_e3_b11_confirmacion_previa(self):
        self.assertEqual(interpretar("Invierte la fuerza").accion, "confirmar")
        self.assertEqual(interpretar("Desactiva la protección").accion, "confirmar")
        r = interpretar("Fuerza a tope")
        self.assertEqual((r.accion, r.valor), ("confirmar", 100))

    def test_e14_si_sin_pendiente_no_aplica(self):
        self.assertEqual(interpretar("Sí").accion, "ignorar")
        self.assertEqual(interpretar("Cancela").accion, "ignorar")


if __name__ == "__main__":
    unittest.main(verbosity=2)
