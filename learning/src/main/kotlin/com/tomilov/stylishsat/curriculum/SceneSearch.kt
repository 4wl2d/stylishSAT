package com.tomilov.stylishsat.curriculum

import com.tomilov.stylishsat.domain.TextQuery

/** Scenes by title, goal or district. A phrase can be found only once it is collected, so a search never gives a new scene away. */
fun RoamBook.search(query: TextQuery, collected: Set<String>): List<Scene> = scenes.filter { scene ->
    query.matches(scene.title.en, scene.title.ru, scene.goal.en, scene.goal.ru, scene.district.title.en, scene.district.title.ru,
        if (scene.skillId in collected) scene.phrase else "")
}
