package com.valghora.shrimpl.plugin;

import android.os.Bundle;

/**
 * The connection between Shrimpl and a plugin app (docs/SHRIMPL_SPEC.md R17.4). Everything is one call by name, so that a newer
 * side can add calls without changing this file: installed plugins have it built in.
 */
interface IShrimplPlugin {
    Bundle call(String method, in Bundle args);
}
