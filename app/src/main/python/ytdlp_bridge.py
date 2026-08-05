import yt_dlp

def get_audio_url(video_url):
    ydl_opts = {
        'format': 'bestaudio[ext=m4a]/bestaudio',
        'geturl': True,
        'quiet': True,
        'no_warnings': True,
    }
    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            extracted_url = ydl.extract_info(video_url, download=False)
            if isinstance(extracted_url, dict):
                return extracted_url.get('url')
            return str(extracted_url)
    except Exception as e:
        return None